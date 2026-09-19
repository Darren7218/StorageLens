package com.example.storagelens.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

class DuplicateFinder {
    suspend fun findDuplicates(
        files: List<ScannedFile>,
        onProgress: suspend (Int, Int) -> Unit = { _, _ -> }
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val sizeGroups = files.asSequence().filter { it.size > 0 && it.file.exists() }
            .groupBy { it.size }.values.filter { it.size > 1 }
        val total = sizeGroups.sumOf { it.size }
        var done = 0
        val out = mutableListOf<DuplicateGroup>()

        for (group in sizeGroups) {
            coroutineContext.ensureActive()
            val quickGroups = linkedMapOf<String, MutableList<ScannedFile>>()
            for (item in group) {
                val q = runCatching { quickHash(item.file, item.size) }.getOrNull()
                if (q != null) quickGroups.getOrPut(q) { mutableListOf() }.add(item)
                done++
                if (done % 20 == 0 || done == total) onProgress(done, total)
            }

            for (likely in quickGroups.values.filter { it.size > 1 }) {
                val fullGroups = linkedMapOf<String, MutableList<ScannedFile>>()
                for (item in likely) {
                    val h = runCatching { sha256(item.file) }.getOrNull() ?: continue
                    fullGroups.getOrPut(h) { mutableListOf() }.add(item)
                }
                for ((hash, same) in fullGroups) {
                    if (same.size > 1) out += DuplicateGroup(hash, same.first().size, same.sortedByDescending { it.lastModified })
                }
            }
        }
        out.sortedByDescending { it.reclaimableBytes }
    }

    private fun quickHash(file: File, size: Long): String {
        val md = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(64 * 1024)
        RandomAccessFile(file, "r").use { raf ->
            raf.read(b).takeIf { it > 0 }?.let { md.update(b, 0, it) }
            if (size > b.size) {
                raf.seek((size - b.size).coerceAtLeast(0L))
                raf.read(b).takeIf { it > 0 }?.let { md.update(b, 0, it) }
            }
        }
        md.update(size.toString().toByteArray())
        return md.digest().hex()
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val b = ByteArray(256 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val n = input.read(b)
                if (n <= 0) break
                md.update(b, 0, n)
            }
        }
        return md.digest().hex()
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}
