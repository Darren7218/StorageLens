package com.example.storagelens.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

class SimilarPhotoFinder {
    private data class Fingerprint(
        val file: ScannedFile,
        val hash: Long,
        val width: Int,
        val height: Int
    )

    suspend fun findSimilar(
        files: List<ScannedFile>,
        onProgress: suspend (Int, Int) -> Unit = { _, _ -> }
    ): List<SimilarPhotoGroup> = withContext(Dispatchers.IO) {
        val images = files.asSequence()
            .filter { it.category == FileCategory.IMAGE && it.size in 20_000L..150_000_000L && it.file.exists() }
            .take(4000)
            .toList()

        val fps = ArrayList<Fingerprint>(images.size)
        images.forEachIndexed { index, file ->
            coroutineContext.ensureActive()
            try { fingerprint(file)?.let(fps::add) } catch (_: RuntimeException) { /* Malformed image; keep scanning. */ }
            if (index % 20 == 0 || index == images.lastIndex) onProgress(index + 1, images.size)
        }

        if (fps.size < 2) return@withContext emptyList()
        val parent = IntArray(fps.size) { it }
        fun find(x: Int): Int {
            var a = x
            while (parent[a] != a) { parent[a] = parent[parent[a]]; a = parent[a] }
            return a
        }
        fun union(a: Int, b: Int) {
            val ra = find(a); val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        // If two 64-bit hashes differ by <=7 bits, at least one of the 8 byte-sized
        // segments is identical. The index avoids a full O(n^2) comparison.
        val segmentIndex = HashMap<Int, MutableList<Int>>()
        for (i in fps.indices) {
            coroutineContext.ensureActive()
            val current = fps[i]
            val candidates = HashSet<Int>()
            for (segment in 0 until 8) {
                val byte = ((current.hash ushr (segment * 8)) and 0xffL).toInt()
                val key = (segment shl 8) or byte
                segmentIndex[key]?.let(candidates::addAll)
            }
            for (j in candidates) {
                val other = fps[j]
                if (aspectClose(current, other) && java.lang.Long.bitCount(current.hash xor other.hash) <= 7) {
                    union(i, j)
                }
            }
            for (segment in 0 until 8) {
                val byte = ((current.hash ushr (segment * 8)) and 0xffL).toInt()
                val key = (segment shl 8) or byte
                segmentIndex.getOrPut(key) { mutableListOf() }.add(i)
            }
        }

        fps.indices.groupBy(::find).values
            .filter { it.size > 1 }
            .map { ids ->
                SimilarPhotoGroup(
                    files = ids.map { fps[it].file }.sortedByDescending { it.lastModified },
                    similarityHint = "Perceptual dHash distance ≤ 7"
                )
            }
            .sortedByDescending { group -> group.files.sumOf { it.size } }
    }

    private fun aspectClose(a: Fingerprint, b: Fingerprint): Boolean {
        if (a.height <= 0 || b.height <= 0) return false
        val arA = a.width.toDouble() / a.height
        val arB = b.width.toDouble() / b.height
        return abs(arA - arB) / maxOf(arA, arB) <= 0.08
    }

    private fun fingerprint(item: ScannedFile): Fingerprint? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(item.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(item.path, opts) ?: return null
        val small = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        if (small !== bitmap) bitmap.recycle()

        var hash = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = gray(small.getPixel(x, y))
                val right = gray(small.getPixel(x + 1, y))
                if (left > right) hash = hash or (1L shl bit)
                bit++
            }
        }
        small.recycle()
        return Fingerprint(item, hash, bounds.outWidth, bounds.outHeight)
    }

    private fun gray(pixel: Int): Int {
        val r = (pixel shr 16) and 0xff
        val g = (pixel shr 8) and 0xff
        val b = pixel and 0xff
        return (r * 299 + g * 587 + b * 114) / 1000
    }
}
