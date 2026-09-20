package com.example.storagelens.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DuplicateFinderTest {
    @get:Rule val temp = TemporaryFolder()
    private fun snapshot(file: File) = ScannedFile(file, file.path, file.name, file.length(), file.lastModified(), FileCategory.OTHER)

    @Test fun equalHeadAndTailStillRequireFullContentMatch() = runBlocking {
        val content = ByteArray(256 * 1024) { 65 }
        val a = temp.newFile("a").apply { writeBytes(content) }
        val b = temp.newFile("b").apply { writeBytes(content) }
        content[128 * 1024] = 66
        val c = temp.newFile("different-middle").apply { writeBytes(content) }
        val groups = DuplicateFinder().findDuplicates(listOf(a, b, c).map(::snapshot))
        assertEquals(1, groups.size)
        assertEquals(setOf(a.path, b.path), groups.single().files.map { it.path }.toSet())
    }

    @Test fun changedFilesAreExcludedFromHashGroups() = runBlocking {
        val a = temp.newFile("a").apply { writeText("same") }
        val b = temp.newFile("b").apply { writeText("same") }
        val indexed = listOf(a, b).map(::snapshot)
        b.appendText("more")
        assertTrue(DuplicateFinder().findDuplicates(indexed).isEmpty())
    }

    @Test fun cancellationIsNotReportedAsSuccessfulResults() = runBlocking {
        val files = (1..2).map { temp.newFile("file$it").apply { writeText("same") } }.map(::snapshot)
        try {
            DuplicateFinder().findDuplicates(files) { _, _ -> throw CancellationException("User cancelled") }
            fail("Expected cancellation to propagate")
        } catch (_: CancellationException) { /* expected */ }
    }
}
