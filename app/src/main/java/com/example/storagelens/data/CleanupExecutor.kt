package com.example.storagelens.data

import java.io.File
import java.security.MessageDigest

/** Called only on Dispatchers.IO after an explicit confirmation. Never deletes recursively. */
class CleanupExecutor(private val root: File) {
    data class Result(val deleted: Set<String>, val bytes: Long, val skipped: Int)

    fun delete(
        requested: Collection<String>,
        indexed: List<ScannedFile>,
        exclusions: Set<String>,
        duplicateGroups: List<DuplicateGroup> = emptyList()
    ): Result {
        val byPath = indexed.associateBy { it.path }
        val selected = requested.toSet()
        val groups = duplicateGroups.flatMap { g -> g.files.map { it.path to g } }.toMap()
        val deleted = mutableSetOf<String>()
        var bytes = 0L
        for (path in selected) {
            val item = byPath[path] ?: continue
            val ok = runCatching {
                if (!CleanupPolicy.isAllowed(item.file, root, exclusions) || !CleanupPolicy.isUnchanged(item)) return@runCatching false
                val group = groups[path]
                if (group != null) {
                    // Keep at least one unselected, unchanged and still identical copy.
                    val keeper = group.files.firstOrNull {
                        it.path !in selected && CleanupPolicy.isUnchanged(it) &&
                            CleanupPolicy.isAllowed(it.file, root) && hash(it.file) == group.hash
                    } ?: return@runCatching false
                    if (hash(item.file) != group.hash || !CleanupPolicy.isUnchanged(keeper)) return@runCatching false
                }
                // Re-check after hashing: the scan may have happened minutes ago.
                CleanupPolicy.isUnchanged(item) && CleanupPolicy.isAllowed(item.file, root, exclusions) && item.file.delete()
            }.getOrDefault(false)
            if (ok) { deleted += path; bytes += item.size }
        }
        return Result(deleted, bytes, selected.size - deleted.size)
    }

    fun removeEmpty(folders: List<EmptyFolder>, exclusions: Set<String>): Set<String> =
        folders.sortedByDescending { it.path.length }.mapNotNull { folder ->
            val file = File(folder.path)
            val standard = setOf("android", "dcim", "download", "documents", "pictures", "movies", "music", "podcasts", "ringtones", "alarms", "notifications")
            runCatching {
                val topLevel = file.parentFile?.canonicalFile == root.canonicalFile
                if (CleanupPolicy.isAllowed(file, root, exclusions) && !(topLevel && file.name.lowercase() in standard) &&
                    file.isDirectory && file.lastModified() == folder.lastModified && file.listFiles()?.isEmpty() == true && file.delete()) folder.path else null
            }.getOrNull()
        }.toSet()

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { stream ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
