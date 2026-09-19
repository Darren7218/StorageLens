package com.example.storagelens.data

import android.content.Context
import android.content.pm.PackageManager
import com.example.storagelens.util.daysAgo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class CleanupAnalyzer(private val context: Context) {
    fun safeFileCandidates(files: List<ScannedFile>): List<CleanCandidate> {
        val out = LinkedHashMap<String, CleanCandidate>()
        for (f in files) {
            val path = f.path.replace('\\', '/').lowercase()
            val ext = f.name.substringAfterLast('.', "").lowercase()
            val age = daysAgo(f.lastModified)

            when {
                isThumbnailCache(path) -> out[f.path] = CleanCandidate(f, CleanupKind.THUMBNAIL, "Generated thumbnail cache")
                ext in setOf("crdownload", "part", "partial", "download") && age >= 7 ->
                    out[f.path] = CleanCandidate(f, CleanupKind.PARTIAL, "Stale partial download (${age}d)")
                ext in setOf("tmp", "temp", "log", "dmp") && age >= 14 ->
                    out[f.path] = CleanCandidate(f, CleanupKind.TEMP, "Old temporary/log file (${age}d)")
                ext == "bak" && age >= 90 ->
                    out[f.path] = CleanCandidate(f, CleanupKind.TEMP, "Old backup/temp file (${age}d)")
            }
        }
        return out.values.sortedByDescending { it.file.size }
    }

    fun reviewImages(files: List<ScannedFile>): List<ReviewImage> = files.asSequence()
        .filter { it.category == FileCategory.IMAGE }
        .mapNotNull { f ->
            val p = f.path.replace('\\', '/').lowercase()
            val n = f.name.lowercase()
            when {
                p.contains("/screenshots/") || n.startsWith("screenshot") || n.startsWith("screen_") || n.startsWith("screencapture") ->
                    ReviewImage(f, "Screenshot")
                p.contains("/meme") || n.contains("meme") -> ReviewImage(f, "Meme-named image/folder")
                else -> null
            }
        }
        .sortedByDescending { it.file.size }
        .toList()

    suspend fun analyzeApks(files: List<ScannedFile>): List<ApkCandidate> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        files.asSequence().filter { it.name.endsWith(".apk", ignoreCase = true) }.map { f ->
            val archive = runCatching {
                pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(0L))
            }.getOrNull()

            if (archive == null) {
                ApkCandidate(f, null, null, null, null, null,
                    if (daysAgo(f.lastModified) >= 30) ApkStatus.INVALID else ApkStatus.UNKNOWN)
            } else {
                val pkg = archive.packageName
                val installed = runCatching {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0L))
                }.getOrNull()
                val apkCode = archive.longVersionCode
                val installedCode = installed?.longVersionCode
                val status = when {
                    installed == null -> ApkStatus.NOT_INSTALLED
                    installedCode != null && installedCode >= apkCode -> ApkStatus.REPLACED
                    installedCode != null && installedCode < apkCode -> ApkStatus.UPDATE_COPY
                    else -> ApkStatus.UNKNOWN
                }
                ApkCandidate(
                    file = f,
                    packageName = pkg,
                    apkVersionName = archive.versionName,
                    apkVersionCode = apkCode,
                    installedVersionName = installed?.versionName,
                    installedVersionCode = installedCode,
                    status = status
                )
            }
        }.sortedByDescending { it.file.size }.toList()
    }

    private fun isThumbnailCache(path: String): Boolean =
        path.contains("/.thumbnails/") || path.endsWith("/.thumbnails") ||
            path.contains("/dcim/.thumbnails/") || path.contains("/pictures/.thumbnails/")
}
