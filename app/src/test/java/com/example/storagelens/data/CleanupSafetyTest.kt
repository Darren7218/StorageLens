package com.example.storagelens.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class CleanupSafetyTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private fun item(file: File, category: FileCategory = FileCategory.OTHER) =
        ScannedFile(file, file.absolutePath, file.name, file.length(), file.lastModified(), category)
    private fun make(root: File, path: String, content: String = "test"): File = File(root, path).apply {
        requireNotNull(parentFile).mkdirs(); writeText(content); setLastModified(now - 100L * 86_400_000L)
    }
    private fun hash(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun backupsAndGenericLogsAreNeverRecommended() {
        val root = temp.newFolder()
        listOf("Documents/important.bak", "Documents/research.log", "Documents/draft.tmp", "cache/session.log").forEach {
            assertNull(CleanupPolicy.recommended(item(make(root, it)), now))
        }
    }
    @Test fun staleCacheAndPartialsAreRecommendedButRecentOrUnknownDatesAreNot() {
        val root = temp.newFolder()
        val cache = item(make(root, "cache/work.tmp"))
        assertNotNull(CleanupPolicy.recommended(cache, now))
        assertNotNull(CleanupPolicy.recommended(item(make(root, "Download/update.part")), now))
        assertNull(CleanupPolicy.recommended(cache.copy(lastModified = now - 1000), now))
        assertNull(CleanupPolicy.recommended(cache.copy(lastModified = 0), now))
        assertNull(CleanupPolicy.recommended(cache.copy(lastModified = now + 1000), now))
    }
    @Test fun pathBoundariesDoNotConfuseSiblingFolders() {
        assertTrue(CleanupPolicy.isWithin("/storage/photos/a.jpg", "/storage/photos"))
        assertFalse(CleanupPolicy.isWithin("/storage/photos-old/a.jpg", "/storage/photos"))
    }
    @Test fun outsideProtectedAndSymbolicPathsCannotBeDeleted() {
        val root = temp.newFolder()
        val outside = temp.newFile()
        val excluded = make(root, "important/a.txt")
        val privateFile = make(root, "Android/data/pkg/file")
        val obb = make(root, "Android/obb/pkg/file")
        val alias = File(root, "link")
        Files.createSymbolicLink(alias.toPath(), outside.toPath())
        val linkedDirectory = File(root, "linked-dir")
        Files.createSymbolicLink(linkedDirectory.toPath(), requireNotNull(excluded.parentFile).toPath())
        val throughParent = File(linkedDirectory, "a.txt")
        val result = CleanupExecutor(root).delete(listOf(outside.path, excluded.path, privateFile.path, obb.path, alias.path, throughParent.path),
            listOf(outside, excluded, privateFile, obb, alias, throughParent).map { item(it) }, setOf(requireNotNull(excluded.parent)))
        assertTrue(result.deleted.isEmpty())
        assertEquals(6, result.skipped)
        assertTrue(outside.exists()); assertTrue(excluded.exists()); assertTrue(privateFile.exists()); assertTrue(obb.exists())
    }
    @Test fun staleSnapshotAndUnknownPathsAreSkipped() {
        val root = temp.newFolder()
        val changed = make(root, "a.txt")
        val scanned = item(changed)
        changed.appendText("changed")
        val unknown = make(root, "b.txt")
        val result = CleanupExecutor(root).delete(listOf(changed.path, unknown.path), listOf(scanned), emptySet())
        assertEquals(2, result.skipped); assertTrue(changed.exists()); assertTrue(unknown.exists())
    }
    @Test fun selectedDuplicateCopiesKeepOneVerifiedOriginal() {
        val root = temp.newFolder()
        val files = listOf("one", "two", "three").map { item(make(root, it, "same")) }
        val group = DuplicateGroup(hash(files[0].file), 4L, files)
        val result = CleanupExecutor(root).delete(files.drop(1).map { it.path }, files, emptySet(), listOf(group))
        assertEquals(2, result.deleted.size); assertEquals(8L, result.bytes)
        assertTrue(files[0].file.exists())
    }
    @Test fun selectingEveryDuplicateDeletesNothing() {
        val root = temp.newFolder()
        val files = listOf("one", "two").map { item(make(root, it, "same")) }
        val result = CleanupExecutor(root).delete(files.map { it.path }, files, emptySet(), listOf(DuplicateGroup(hash(files[0].file), 4L, files)))
        assertTrue(result.deleted.isEmpty()); assertEquals(2, result.skipped)
    }
    @Test fun missingKeeperOrChangedContentPreventsDuplicateDeletion() {
        val root = temp.newFolder()
        val keeper = item(make(root, "keep", "same"))
        val copy = item(make(root, "copy", "same"))
        val group = DuplicateGroup(hash(keeper.file), 4L, listOf(keeper, copy))
        // Even same-size changes with restored mtime must fail the content check.
        keeper.file.writeText("diff"); keeper.file.setLastModified(keeper.lastModified)
        assertTrue(CleanupExecutor(root).delete(listOf(copy.path), group.files, emptySet(), listOf(group)).deleted.isEmpty())
        keeper.file.delete()
        assertTrue(CleanupExecutor(root).delete(listOf(copy.path), group.files, emptySet(), listOf(group)).deleted.isEmpty())
        assertTrue(copy.file.exists())
    }
    @Test fun emptyFolderCleanupNeverRemovesNonEmptyOrStandardFolders() {
        val root = temp.newFolder()
        val standard = File(root, "DCIM").apply { mkdirs() }
        val empty = File(root, "old-folder").apply { mkdirs() }
        val occupied = requireNotNull(make(root, "occupied/file").parentFile)
        val folders = listOf(standard, empty, occupied).map { EmptyFolder(it.path, it.name, it.lastModified()) }
        assertEquals(setOf(empty.path), CleanupExecutor(root).removeEmpty(folders, emptySet()))
        assertTrue(standard.exists()); assertTrue(occupied.exists())
    }
    @Test fun reviewCategoriesDoNotTreatMarkersAsZeroByteJunk() {
        val root = temp.newFolder()
        val marker = item(make(root, ".nomedia", ""))
        val backup = item(make(root, "Documents/my.bak"))
        val download = item(make(root, "Download/old.pdf"), FileCategory.DOCUMENT)
        val result = ReviewAnalyzer.analyze(listOf(marker, backup, download), now)
        assertFalse(result.any { it.file.path == marker.path })
        assertTrue(result.any { it.file.path == backup.path && it.kind == ReviewKind.ARCHIVES })
        assertTrue(result.any { it.file.path == download.path && it.kind == ReviewKind.DOWNLOADS })
    }
    @Test fun countsOnlySuccessfulDistinctDeletes() {
        val root = temp.newFolder()
        val file = item(make(root, "once", "four"))
        val result = CleanupExecutor(root).delete(listOf(file.path, file.path), listOf(file), emptySet())
        assertEquals(1, result.deleted.size); assertEquals(4L, result.bytes); assertEquals(0, result.skipped)
    }
    @Test fun appTotalsDoNotCountCacheTwice() {
        val app = AppUsageInfo("pkg", "App", false, 0, 0, 100, 200, 50, 0, "")
        assertEquals(300L, app.totalBytes)
    }
}
