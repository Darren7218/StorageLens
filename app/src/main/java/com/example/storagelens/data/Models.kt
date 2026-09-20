package com.example.storagelens.data

import java.io.File

enum class FileCategory(val label: String) {
    IMAGE("Images"), VIDEO("Videos"), AUDIO("Audio"), DOCUMENT("Documents"),
    ARCHIVE("Archives"), APK("APKs"), OTHER("Other")
}

data class ScannedFile(
    val file: File,
    val path: String,
    val name: String,
    val size: Long,
    val lastModified: Long,
    val category: FileCategory
)

data class FolderStat(
    val path: String,
    val name: String,
    val size: Long,
    val fileCount: Int,
    val lastModified: Long
)

data class EmptyFolder(val path: String, val name: String, val lastModified: Long)

data class DuplicateGroup(val hash: String, val sizeEach: Long, val files: List<ScannedFile>) {
    val reclaimableBytes: Long get() = sizeEach * (files.size - 1).coerceAtLeast(0)
}

data class SimilarPhotoGroup(val files: List<ScannedFile>, val similarityHint: String)

enum class CleanupKind(val label: String) {
    TEMP("Temp / logs"), PARTIAL("Partial downloads"), THUMBNAIL("Thumbnails"),
    OLD_APK("Old / replaced APKs"), DUPLICATE("Exact duplicates")
}

data class CleanCandidate(
    val file: ScannedFile,
    val kind: CleanupKind,
    val reason: String
)

enum class ApkStatus(val label: String, val safeToDelete: Boolean) {
    REPLACED("Installed version is same/newer", true),
    INVALID("Unreadable APK — review manually", false),
    UPDATE_COPY("APK is newer than installed app", false),
    NOT_INSTALLED("App is not currently installed", false),
    UNKNOWN("Could not compare", false)
}

data class ApkCandidate(
    val file: ScannedFile,
    val packageName: String?,
    val apkVersionName: String?,
    val apkVersionCode: Long?,
    val installedVersionName: String?,
    val installedVersionCode: Long?,
    val status: ApkStatus
)

data class ReviewImage(val file: ScannedFile, val reason: String)

data class AppUsageInfo(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val firstInstallTime: Long,
    val lastTimeUsed: Long,
    val appBytes: Long?,
    val dataBytes: Long?,
    val cacheBytes: Long?,
    val cleanupScore: Int,
    val cleanupReason: String
) {
    // Android dataBytes already includes cacheBytes.
    val totalBytes: Long?
        get() = if (appBytes == null && dataBytes == null && cacheBytes == null) null
        else (appBytes ?: 0L) + (dataBytes ?: 0L)
}

data class ScanProgress(val filesSeen: Int = 0, val bytesSeen: Long = 0L, val currentPath: String = "")

data class StorageScanResult(
    val files: List<ScannedFile>,
    val folders: List<FolderStat>,
    val emptyFolders: List<EmptyFolder>,
    val categoryBytes: Map<FileCategory, Long>,
    val skippedFolders: Int = 0
)
