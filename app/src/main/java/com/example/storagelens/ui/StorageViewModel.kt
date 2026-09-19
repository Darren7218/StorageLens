package com.example.storagelens.ui

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.storagelens.data.*
import com.example.storagelens.util.formatBytes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class StorageUiState(
    val hasAllFilesAccess: Boolean = Environment.isExternalStorageManager(),
    val hasUsageAccess: Boolean = false,
    val deepScanning: Boolean = false,
    val appsLoading: Boolean = false,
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
    val apps: List<AppUsageInfo> = emptyList(),
    val message: String? = null
) {
    val duplicateDeletePaths: Set<String> get() = duplicateGroups.flatMap { g ->
        val keep = g.files.maxByOrNull { it.lastModified }?.path
        g.files.map { it.path }.filter { it != keep }
    }.toSet()

    val safeApkPaths: Set<String> get() = apkCandidates
        .filter { it.status.safeToDelete }
        .map { it.file.path }.toSet()

    val safeFilePaths: Set<String> get() = safeCandidates.map { it.file.path }.toSet()
    val safeDeletePaths: Set<String> get() = safeFilePaths + safeApkPaths + duplicateDeletePaths

    val safeReclaimBytes: Long get() {
        val sizeByPath = files.associate { it.path to it.size }
        return safeDeletePaths.sumOf { sizeByPath[it] ?: 0L }
    }
}

class StorageViewModel(app: Application) : AndroidViewModel(app) {
    private val scanner = StorageScanner()
    private val duplicates = DuplicateFinder()
    private val similar = SimilarPhotoFinder()
    private val analyzer = CleanupAnalyzer(app)
    private val appsRepo = AppRepository(app)

    private val _state = MutableStateFlow(StorageUiState(hasUsageAccess = appsRepo.hasUsageAccess()))
    val state = _state.asStateFlow()

    fun refreshPermissions() = _state.update {
        it.copy(hasAllFilesAccess = Environment.isExternalStorageManager(), hasUsageAccess = appsRepo.hasUsageAccess())
    }

    fun deepScan() = viewModelScope.launch {
        if (!Environment.isExternalStorageManager()) {
            _state.update { it.copy(message = "Grant All files access first.") }
            return@launch
        }
        _state.update { it.copy(deepScanning = true, phase = "Indexing shared storage", secondaryDone = 0, secondaryTotal = 0) }
        try {
            val result = scanner.scan { p -> _state.update { it.copy(scanProgress = p) } }
            val safe = analyzer.safeFileCandidates(result.files)
            val review = analyzer.reviewImages(result.files)
            _state.update {
                it.copy(
                    files = result.files,
                    folders = result.folders,
                    emptyFolders = result.emptyFolders,
                    categoryBytes = result.categoryBytes,
                    safeCandidates = safe,
                    reviewImages = review,
                    phase = "Finding exact duplicates"
                )
            }

            val dupes = duplicates.findDuplicates(result.files) { d, t ->
                _state.update { it.copy(secondaryDone = d, secondaryTotal = t) }
            }
            _state.update { it.copy(duplicateGroups = dupes, phase = "Comparing photos", secondaryDone = 0, secondaryTotal = 0) }

            val similarPhotos = similar.findSimilar(result.files) { d, t ->
                _state.update { it.copy(secondaryDone = d, secondaryTotal = t) }
            }
            _state.update { it.copy(similarPhotoGroups = similarPhotos, phase = "Checking APK installers", secondaryDone = 0, secondaryTotal = 0) }

            val apks = analyzer.analyzeApks(result.files)
            _state.update {
                it.copy(
                    apkCandidates = apks,
                    deepScanning = false,
                    phase = "Ready",
                    message = "Deep scan complete: ${result.files.size} files indexed."
                )
            }
        } catch (t: Throwable) {
            _state.update { it.copy(deepScanning = false, phase = "Ready", message = "Scan failed: ${t.message}") }
        }
    }

    fun loadApps(includeSystem: Boolean) = viewModelScope.launch {
        refreshPermissions()
        _state.update { it.copy(appsLoading = true) }
        runCatching { appsRepo.loadApps(includeSystem) }
            .onSuccess { list -> _state.update { it.copy(appsLoading = false, apps = list) } }
            .onFailure { e -> _state.update { it.copy(appsLoading = false, message = "App scan failed: ${e.message}") } }
    }

    fun cleanSafe() = viewModelScope.launch {
        val snapshot = _state.value
        deleteFilesInternal(snapshot.safeDeletePaths, false)
        var dirs = 0
        snapshot.emptyFolders.sortedByDescending { it.path.length }.forEach { folder ->
            val f = File(folder.path)
            if (f.isDirectory && f.listFiles()?.isEmpty() == true && f.delete()) dirs++
        }
        _state.update { it.copy(emptyFolders = it.emptyFolders.filter { e -> File(e.path).exists() }) }
        if (dirs > 0) _state.update { it.copy(message = (it.message ?: "Cleanup complete") + " • removed $dirs empty folder(s).") }
    }

    fun deleteFiles(paths: Collection<String>) = viewModelScope.launch { deleteFilesInternal(paths, true) }

    private fun deleteFilesInternal(paths: Collection<String>, announce: Boolean) {
        var bytes = 0L
        val deleted = mutableSetOf<String>()
        val stateNow = _state.value
        val byPath = stateNow.files.associateBy { it.path }
        for (path in paths.distinct()) {
            val normalized = path.replace('\\', '/')
            if (normalized.contains("/Android/data/") || normalized.contains("/Android/obb/")) continue
            val item = byPath[path]
            val f = item?.file ?: File(path)
            if (f.isFile && runCatching { f.delete() }.getOrDefault(false)) {
                bytes += item?.size ?: 0L
                deleted += path
            }
        }
        if (deleted.isEmpty() && announce) {
            _state.update { it.copy(message = "Nothing was deleted.") }
            return
        }

        _state.update { old ->
            old.copy(
                files = old.files.filterNot { it.path in deleted },
                safeCandidates = old.safeCandidates.filterNot { it.file.path in deleted },
                apkCandidates = old.apkCandidates.filterNot { it.file.path in deleted },
                reviewImages = old.reviewImages.filterNot { it.file.path in deleted },
                duplicateGroups = old.duplicateGroups.mapNotNull { g ->
                    val left = g.files.filterNot { it.path in deleted }
                    if (left.size > 1) g.copy(files = left) else null
                },
                similarPhotoGroups = old.similarPhotoGroups.mapNotNull { g ->
                    val left = g.files.filterNot { it.path in deleted }
                    if (left.size > 1) g.copy(files = left) else null
                },
                message = "Deleted ${deleted.size} file(s), freed ${formatBytes(bytes)}."
            )
        }
    }

    fun removeEmptyFolders() = viewModelScope.launch {
        var count = 0
        _state.value.emptyFolders.sortedByDescending { it.path.length }.forEach { e ->
            val f = File(e.path)
            if (f.isDirectory && f.listFiles()?.isEmpty() == true && f.delete()) count++
        }
        _state.update { it.copy(emptyFolders = it.emptyFolders.filter { e -> File(e.path).exists() }, message = "Removed $count empty folder(s).") }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
