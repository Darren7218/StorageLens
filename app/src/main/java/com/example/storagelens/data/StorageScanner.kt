package com.example.storagelens.data

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.ArrayDeque
import kotlin.coroutines.coroutineContext

class StorageScanner {
    suspend fun scan(exclusions: Set<String> = emptySet(), onProgress: suspend (ScanProgress) -> Unit = {}): StorageScanResult =
        withContext(Dispatchers.IO) {
            val root = Environment.getExternalStorageDirectory().canonicalFile
            val rootPath = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
            val stack = ArrayDeque<File>().apply { add(root) }
            val visited = HashSet<String>()
            val files = ArrayList<ScannedFile>()
            val folders = HashMap<String, Acc>()
            val emptyFolders = ArrayList<EmptyFolder>()
            val categories = FileCategory.entries.associateWith { 0L }.toMutableMap()
            var skipped = 0
            var seen = 0
            var bytes = 0L

            while (stack.isNotEmpty()) {
                coroutineContext.ensureActive()
                val f = stack.removeLast()
                val path = runCatching { f.canonicalPath }.getOrElse { f.absolutePath }

                if (path != rootPath && !CleanupPolicy.isAllowed(f, root, exclusions)) continue

                if (f.isDirectory) {
                    if (!visited.add(path)) continue
                    if (isProtectedAndroidPath(path, rootPath)) continue
                    val children = runCatching { f.listFiles() }.getOrNull()
                    if (children == null) skipped++
                    if (children != null) {
                        if (children.isEmpty() && path != rootPath && canSuggestEmptyFolder(path, rootPath)) {
                            emptyFolders += EmptyFolder(path, f.name.ifBlank { path }, f.lastModified())
                        } else {
                            children.forEach(stack::add)
                        }
                    }
                    continue
                }

                if (!f.isFile) continue
                val size = runCatching { f.length() }.getOrDefault(0L)
                val item = ScannedFile(f, path, f.name, size, f.lastModified(), categoryOf(f.name))
                files += item
                categories[item.category] = (categories[item.category] ?: 0L) + size
                seen++
                bytes += size

                var parent = f.parentFile
                while (parent != null && parent.absolutePath.startsWith(root.absolutePath)) {
                    val dir = parent
                    val p = dir.absolutePath
                    folders.getOrPut(p) { Acc(dir.name.ifBlank { p }, dir.lastModified()) }.also {
                        it.bytes += size
                        it.files++
                    }
                    if (p == root.absolutePath) break
                    parent = parent.parentFile
                }

                if (seen % 250 == 0) onProgress(ScanProgress(seen, bytes, path))
            }

            onProgress(ScanProgress(seen, bytes, rootPath))
            StorageScanResult(
                files = files.sortedByDescending { it.size },
                folders = folders.map { (path, a) -> FolderStat(path, a.name, a.bytes, a.files, a.lastModified) }
                    .sortedByDescending { it.size },
                emptyFolders = emptyFolders.sortedBy { it.path.length }.reversed(),
                categoryBytes = categories,
                skippedFolders = skipped
            )
        }

    private data class Acc(
        val name: String,
        val lastModified: Long,
        var bytes: Long = 0L,
        var files: Int = 0
    )

    private fun isProtectedAndroidPath(path: String, root: String): Boolean {
        val normalized = path.replace('\\', '/')
        val r = root.replace('\\', '/')
        return normalized == "$r/Android/data" || normalized.startsWith("$r/Android/data/") ||
            normalized == "$r/Android/obb" || normalized.startsWith("$r/Android/obb/")
    }

    private fun canSuggestEmptyFolder(path: String, root: String): Boolean {
        val relative = path.removePrefix(root).trim('/').lowercase()
        val top = setOf("android", "dcim", "download", "documents", "pictures", "movies", "music", "podcasts", "ringtones", "alarms", "notifications")
        return relative.isNotBlank() && relative !in top
    }

    private fun categoryOf(name: String): FileCategory {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg","jpeg","png","webp","gif","bmp","heic","heif","avif","dng" -> FileCategory.IMAGE
            "mp4","mkv","mov","avi","webm","3gp","m4v","ts" -> FileCategory.VIDEO
            "mp3","aac","m4a","wav","flac","ogg","opus","amr" -> FileCategory.AUDIO
            "pdf","doc","docx","xls","xlsx","ppt","pptx","txt","csv","md","epub","rtf" -> FileCategory.DOCUMENT
            "zip","rar","7z","tar","gz","bz2","xz" -> FileCategory.ARCHIVE
            "apk","apks","xapk","apkm" -> FileCategory.APK
            else -> FileCategory.OTHER
        }
    }
}
