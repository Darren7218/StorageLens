package com.example.storagelens.ui

import android.app.Application
import android.media.MediaScannerConnection
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.storagelens.data.*
import com.example.storagelens.util.formatBytes
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

data class StorageUiState(
    val hasAllFilesAccess: Boolean = Environment.isExternalStorageManager(),
    val hasUsageAccess: Boolean = false,
    val deepScanning: Boolean = false,
    val cleaning: Boolean = false,
    val appsLoading: Boolean = false,
    val hasScanned: Boolean = false,
    val lastScan: Long = 0,
    val skippedFolders: Int = 0,
    val phase: String = "Ready",
    val scanProgress: ScanProgress = ScanProgress(),
    val secondaryDone: Int = 0,
    val secondaryTotal: Int = 0,
    val files: List<ScannedFile> = emptyList(),
    val folders: List<FolderStat> = emptyList(),
    val emptyFolders: List<EmptyFolder> = emptyList(),
    val categoryBytes: Map<FileCategory, Long> = emptyMap(),
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val similarPhotoGroups: List<SimilarPhotoGroup> = emptyList(),
    val safeCandidates: List<CleanCandidate> = emptyList(),
    val apkCandidates: List<ApkCandidate> = emptyList(),
    val reviewImages: List<ReviewImage> = emptyList(),
    val reviewCandidates: List<ReviewCandidate> = emptyList(),
    val exclusions: Set<String> = emptySet(),
    val history: List<CleanupRecord> = emptyList(),
    val apps: List<AppUsageInfo> = emptyList(),
    val message: String? = null
) {
    val busy: Boolean get() = deepScanning || cleaning
    val duplicateDeletePaths: Set<String> get() = duplicateGroups.flatMap { g ->
        g.files.sortedWith(compareByDescending<ScannedFile> { it.lastModified }.thenBy { it.path }).drop(1).map { it.path }
    }.toSet()
    val safeApkPaths: Set<String> get() = apkCandidates.filter {
        it.status == ApkStatus.REPLACED && CleanupPolicy.ageDays(it.file.lastModified, System.currentTimeMillis()) >= 7
    }.map { it.file.path }.toSet()
    val safeFilePaths: Set<String> get() = safeCandidates.map { it.file.path }.toSet()
    val safeDeletePaths: Set<String> get() {
        val keepers = duplicateGroups.mapNotNull { g ->
            g.files.sortedWith(compareByDescending<ScannedFile> { it.lastModified }.thenBy { it.path }).firstOrNull()?.path
        }.toSet()
        return (safeFilePaths + safeApkPaths + duplicateDeletePaths) - keepers
    }
    val safeReclaimBytes: Long get() {
        val paths = safeDeletePaths
        return files.filter { it.path in paths }.sumOf { it.size }
    }
}

class StorageViewModel(app: Application) : AndroidViewModel(app) {
    private val scanner = StorageScanner()
    private val duplicates = DuplicateFinder()
    private val similar = SimilarPhotoFinder()
    private val analyzer = CleanupAnalyzer(app)
    private val appsRepo = AppRepository(app)
    private val preferences = CleanupPreferences(app)
    private val executor = CleanupExecutor(Environment.getExternalStorageDirectory().canonicalFile)
    private var scanJob: Job? = null
    private val _state = MutableStateFlow(StorageUiState(
        hasUsageAccess = appsRepo.hasUsageAccess(), exclusions = preferences.exclusions(), history = preferences.history()
    ))
    val state = _state.asStateFlow()

    fun refreshPermissions() = _state.update {
        it.copy(hasAllFilesAccess = Environment.isExternalStorageManager(), hasUsageAccess = appsRepo.hasUsageAccess())
    }

    fun deepScan() {
        if (_state.value.busy) return
        if (!Environment.isExternalStorageManager()) {
            _state.update { it.copy(message = "Grant All files access first.", hasAllFilesAccess = false) }
            return
        }
        _state.update { it.copy(deepScanning = true, phase = "Indexing shared storage", scanProgress = ScanProgress(), secondaryDone = 0, secondaryTotal = 0) }
        scanJob = viewModelScope.launch {
            try {
                val result = scanner.scan(_state.value.exclusions) { p -> _state.update { it.copy(scanProgress = p) } }
                _state.update { it.copy(phase = "Finding exact duplicates") }
                val dupes = duplicates.findDuplicates(result.files) { d, t ->
                    _state.update { it.copy(secondaryDone = d, secondaryTotal = t) }
                }
                _state.update { it.copy(phase = "Comparing photos", secondaryDone = 0, secondaryTotal = 0) }
                val photos = similar.findSimilar(result.files) { d, t ->
                    _state.update { it.copy(secondaryDone = d, secondaryTotal = t) }
                }
                _state.update { it.copy(phase = "Checking installers", secondaryDone = 0, secondaryTotal = 0) }
                val apks = analyzer.analyzeApks(result.files)
                val (safe, review, images) = withContext(Dispatchers.Default) {
                    Triple(analyzer.safeFileCandidates(result.files), ReviewAnalyzer.analyze(result.files), analyzer.reviewImages(result.files))
                }
                // Publish one complete snapshot; cancellation never leaves mixed scan generations.
                _state.update { it.copy(
                    files = result.files, folders = result.folders, emptyFolders = result.emptyFolders,
                    categoryBytes = result.categoryBytes, safeCandidates = safe, reviewImages = images,
                    reviewCandidates = review, duplicateGroups = dupes, similarPhotoGroups = photos,
                    apkCandidates = apks, hasScanned = true, lastScan = System.currentTimeMillis(),
                    skippedFolders = result.skippedFolders,
                    message = "Scan complete: ${result.files.size} files. ${result.skippedFolders} folders could not be read."
                ) }
            } catch (cancelled: CancellationException) {
                _state.update { it.copy(message = "Scan cancelled. Previous completed results retained.") }
                throw cancelled
            } catch (e: Exception) {
                _state.update { it.copy(message = "Scan failed: ${e.message}") }
            } finally {
                _state.update { it.copy(deepScanning = false, phase = "Ready") }
            }
        }
    }

    fun cancelScan() { scanJob?.cancel() }

    fun loadApps(includeSystem: Boolean) {
        if (_state.value.appsLoading) return
        refreshPermissions()
        _state.update { it.copy(appsLoading = true) }
        viewModelScope.launch {
            try {
                val apps = appsRepo.loadApps(includeSystem)
                _state.update { it.copy(apps = apps) }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { _state.update { it.copy(message = "App scan failed: ${e.message}") }
            } finally { _state.update { it.copy(appsLoading = false) } }
        }
    }

    fun protect(path: String) {
        if (_state.value.busy) return
        val canonical = runCatching { File(path).canonicalPath }.getOrNull() ?: return
        val excluded = _state.value.exclusions + canonical
        preferences.saveExclusions(excluded)
        // Keep totals honest: invalidate the old snapshot and request a fresh scan.
        _state.update { StorageUiState(hasAllFilesAccess = it.hasAllFilesAccess, hasUsageAccess = it.hasUsageAccess,
            exclusions = excluded, history = it.history, apps = it.apps, appsLoading = it.appsLoading,
            message = "Protected from scans and deletion. Scan again to refresh results.") }
    }

    fun unprotect(path: String) {
        if (_state.value.busy) return
        val excluded = _state.value.exclusions - path
        preferences.saveExclusions(excluded)
        _state.update { it.copy(exclusions = excluded, message = "Protection removed. Scan again to include these files.") }
    }

    fun deleteFiles(reviewed: List<ScannedFile>) {
        val current = _state.value.files.associateBy { it.path }
        if (reviewed.any { current[it.path] != it }) {
            _state.update { it.copy(message = "Results changed since this review. Review the files again before deleting.") }
            return
        }
        cleanup(reviewed.map { it.path }, false)
    }
    fun removeEmptyFolders() { cleanup(emptyList(), true) }

    private fun cleanup(paths: Collection<String>, removeEmpty: Boolean) {
        val snapshot = _state.value
        if (snapshot.busy) return
        if (!Environment.isExternalStorageManager()) {
            refreshPermissions()
            _state.update { it.copy(message = "All files access was revoked. Grant it before cleaning.") }
            return
        }
        _state.update { it.copy(cleaning = true) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val deleted = executor.delete(paths, snapshot.files, snapshot.exclusions, snapshot.duplicateGroups)
                    val folders = if (removeEmpty) executor.removeEmpty(snapshot.emptyFolders, snapshot.exclusions) else emptySet()
                    val history = preferences.record(CleanupRecord(System.currentTimeMillis(), deleted.deleted.size, deleted.bytes, deleted.skipped, folders.size))
                    Triple(deleted, folders, history)
                }
                val (deleted, removedFolders, history) = result
                val updated = withContext(Dispatchers.Default) {
                    val remaining = snapshot.files.filterNot { it.path in deleted.deleted }
                    val removedItems = snapshot.files.filter { it.path in deleted.deleted }
                    // Accumulate ancestor deltas once instead of checking every file against every folder.
                    val byteDelta = mutableMapOf<String, Long>()
                    val countDelta = mutableMapOf<String, Int>()
                    for (file in removedItems) {
                        var parent = file.file.parentFile
                        while (parent != null) {
                            byteDelta[parent.path] = (byteDelta[parent.path] ?: 0L) + file.size
                            countDelta[parent.path] = (countDelta[parent.path] ?: 0) + 1
                            parent = parent.parentFile
                        }
                    }
                    snapshot.copy(
                        files = remaining,
                        folders = snapshot.folders.filterNot { it.path in removedFolders }.map { folder ->
                            folder.copy(size = (folder.size - (byteDelta[folder.path] ?: 0)).coerceAtLeast(0),
                                fileCount = (folder.fileCount - (countDelta[folder.path] ?: 0)).coerceAtLeast(0))
                        },
                        emptyFolders = snapshot.emptyFolders.filterNot { it.path in removedFolders },
                        categoryBytes = FileCategory.entries.associateWith { cat -> remaining.filter { it.category == cat }.sumOf { it.size } },
                        safeCandidates = snapshot.safeCandidates.filterNot { it.file.path in deleted.deleted },
                        apkCandidates = snapshot.apkCandidates.filterNot { it.file.path in deleted.deleted },
                        reviewImages = snapshot.reviewImages.filterNot { it.file.path in deleted.deleted },
                        reviewCandidates = snapshot.reviewCandidates.filterNot { it.file.path in deleted.deleted },
                        duplicateGroups = snapshot.duplicateGroups.mapNotNull { g ->
                            g.files.filterNot { it.path in deleted.deleted }.let { if (it.size > 1) g.copy(files = it) else null }
                        },
                        similarPhotoGroups = snapshot.similarPhotoGroups.mapNotNull { g ->
                            g.files.filterNot { it.path in deleted.deleted }.let { if (it.size > 1) g.copy(files = it) else null }
                        },
                        history = history,
                        message = "Deleted ${deleted.deleted.size} files (${formatBytes(deleted.bytes)}), removed ${removedFolders.size} folders. Skipped ${deleted.skipped} files (changed, protected, missing, last copy or inaccessible)."
                    )
                }
                _state.update { current -> updated.copy(apps = current.apps, appsLoading = current.appsLoading,
                    hasAllFilesAccess = current.hasAllFilesAccess, hasUsageAccess = current.hasUsageAccess) }
                if (deleted.deleted.isNotEmpty()) runCatching {
                    MediaScannerConnection.scanFile(getApplication(), deleted.deleted.toTypedArray(), null, null)
                }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) {
                _state.update { it.copy(message = "Cleanup interrupted: ${e.message}. Scan again to refresh results.") }
            } finally { _state.update { it.copy(cleaning = false) } }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
