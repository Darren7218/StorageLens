package com.example.storagelens.data

import java.io.File
import java.nio.file.Files

/** Shared by scanning and deletion; a file extension alone never proves that data is junk. */
object CleanupPolicy {
    private const val DAY = 86_400_000L
    fun isWithin(path: String, parent: String): Boolean =
        path == parent || path.startsWith(parent.trimEnd('/') + "/")

    fun isExcluded(path: String, exclusions: Set<String>): Boolean = exclusions.any { isWithin(path, it) }

    fun isAllowed(file: File, root: File, exclusions: Set<String> = emptySet()): Boolean = runCatching {
        val canonical = file.canonicalFile
        val base = root.canonicalFile
        // Reject symlinks, including links in any parent component.
        canonical == file.absoluteFile && canonical != base &&
            isWithin(canonical.path, base.path) &&
            !isWithin(canonical.path, File(base, "Android/data").path) &&
            !isWithin(canonical.path, File(base, "Android/obb").path) &&
            !isExcluded(canonical.path, exclusions) && !Files.isSymbolicLink(file.toPath())
    }.getOrDefault(false)

    fun isUnchanged(item: ScannedFile): Boolean = item.file.isFile &&
        item.file.length() == item.size && item.file.lastModified() == item.lastModified

    fun ageDays(modified: Long, now: Long): Long =
        if (modified <= 0 || modified > now) 0 else (now - modified) / DAY

    fun recommended(file: ScannedFile, now: Long = System.currentTimeMillis()): CleanCandidate? {
        val age = ageDays(file.lastModified, now)
        val parts = file.path.lowercase().split('/')
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return when {
            ".thumbnails" in parts && age >= 7 ->
                CleanCandidate(file, CleanupKind.THUMBNAIL, "Generated thumbnail, unchanged for ${age} days")
            ext in setOf("crdownload", "part", "partial", "download") && age >= 7 ->
                CleanCandidate(file, CleanupKind.PARTIAL, "Incomplete download, unchanged for ${age} days")
            ext in setOf("tmp", "temp") && age >= 14 && file.file.parentFile?.name?.lowercase() in setOf("cache", ".cache", "temp", "tmp") ->
                CleanCandidate(file, CleanupKind.TEMP, "Temporary file in a cache/temp folder, ${age} days old")
            else -> null
        }
    }
}

enum class ReviewKind(val label: String, val description: String) {
    DOWNLOADS("Old downloads", "Downloads unchanged for 30+ days. Age does not mean unused."),
    LARGE("Large files", "Files of 100 MB or more. Check before removing."),
    MESSAGING("Chat media", "Shared WhatsApp and Telegram media. These may be your only copies."),
    ARCHIVES("Archives & backups", "Archives and backup files may be needed for recovery."),
    LOGS("Logs & temp", "Logs, dumps and temporary files unchanged for 14+ days."),
    EMPTY("Zero-byte files", "Empty files for review. App markers and hidden files are excluded.")
}

data class ReviewCandidate(val file: ScannedFile, val kind: ReviewKind)

object ReviewAnalyzer {
    fun analyze(files: List<ScannedFile>, now: Long = System.currentTimeMillis()): List<ReviewCandidate> =
        files.flatMap { file ->
            val parts = file.path.lowercase().split('/')
            val ext = file.name.substringAfterLast('.', "").lowercase()
            val age = CleanupPolicy.ageDays(file.lastModified, now)
            buildList {
                if (parts.any { it == "download" || it == "downloads" } && age >= 30)
                    add(ReviewCandidate(file, ReviewKind.DOWNLOADS))
                if (file.size >= 100L * 1024 * 1024) add(ReviewCandidate(file, ReviewKind.LARGE))
                if (parts.any { it in setOf("whatsapp", "com.whatsapp", "telegram", "org.telegram.messenger") } &&
                    file.category in setOf(FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO, FileCategory.DOCUMENT))
                    add(ReviewCandidate(file, ReviewKind.MESSAGING))
                if (file.category == FileCategory.ARCHIVE || ext in setOf("bak", "backup"))
                    add(ReviewCandidate(file, ReviewKind.ARCHIVES))
                if (ext in setOf("log", "dmp", "tmp", "temp") && age >= 14)
                    add(ReviewCandidate(file, ReviewKind.LOGS))
                if (file.size == 0L && !file.name.startsWith('.') &&
                    ext in setOf("txt", "csv", "log", "tmp", "temp") && age >= 14)
                    add(ReviewCandidate(file, ReviewKind.EMPTY))
            }
        }
}
