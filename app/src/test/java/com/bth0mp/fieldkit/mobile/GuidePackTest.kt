package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuidePackTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = File(folder.root, "library")

    @Test fun previewWritesNothingAndConfirmationUsesReviewedBytesForSearch() {
        var body = "# Compass\nAdjust declination"
        val pack = previewGuides(root, listOf("North.MD", "Kit.txt"), { it }) { body.byteInputStream() }
        assertFalse(root.exists())
        assertEquals(2, pack.count)
        assertEquals(body.toByteArray().size * 2, pack.bytes)
        body = "changed"
        val result = pack.confirm(root)
        assertEquals(2, result.count)
        val hits = searchShelf(root.listFiles()!!.map { importedText(it) }, "declination").hits
        assertEquals(setOf("North.MD", "Kit.txt"), hits.map { it.book }.toSet())
        assertTrue(hits.all { it.read().body.startsWith("# Compass") })
    }

    @Test fun skipsUnsafeUnsupportedAndDuplicateNamesBeforeOpening() {
        val names = listOf("../x.md", "a\\b.txt", "\u202Etxt.md", ".txt", "a.zip", "a.zim", "ok.md", "OK.MD")
        val opened = mutableListOf<String>()
        val pack = previewGuides(root, names, { it }) { opened.add(it); "text".byteInputStream() }
        assertEquals(listOf("ok.md"), opened)
        assertEquals(names.size, pack.rows.size)
        assertEquals(1, pack.count)
    }

    @Test fun existingAndLateConflictsNeverOverwriteOrBlockOtherFiles() {
        root.mkdir()
        File(root, "old.md").writeText("original")
        val pack = previewGuides(root, listOf("OLD.md", "late.txt", "new.md"), { it }) { "new".byteInputStream() }
        assertEquals(2, pack.count)
        File(root, "late.txt").writeText("keep")
        val result = pack.confirm(root)
        assertEquals(1, result.count)
        assertEquals("original", File(root, "old.md").readText())
        assertEquals("keep", File(root, "late.txt").readText())
        assertEquals("new", File(root, "new.md").readText())
        assertEquals(3, root.list()!!.size)
    }

    @Test fun badProvidersInvalidTextAndOversizeAreIsolated() {
        val pack = previewGuides(root, (0..6).toList(), { if (it == 0) throw SecurityException() else "$it.txt" }) {
            when (it) {
                1 -> throw IOException()
                2 -> byteArrayOf(-1).inputStream()
                3 -> " \n".byteInputStream()
                4 -> ByteArray(1_000_001) { 65 }.inputStream()
                5 -> "PK\u0003\u0004\u0000".byteInputStream()
                else -> "usable".byteInputStream()
            }
        }
        assertEquals(7, pack.rows.size)
        assertEquals(1, pack.confirm(root).count)
        assertEquals(listOf("6.txt"), root.list()!!.toList())
    }

    @Test fun boundsSelectionAndActualBytesEvenWithoutMetadata() {
        var inspected = 0
        val pack = previewGuides(root, (1..23).toList(), { inspected++; "$it.md" }) {
            ByteArray(1_000_000) { 65 }.inputStream()
        }
        assertTrue(inspected <= 20)
        assertEquals(3, pack.omitted)
        assertEquals(20, pack.rows.size)
        assertEquals(5_000_000, pack.bytes)
        assertEquals(5, pack.count)
    }

    @Test fun formFeedIsAPageBreakAndOtherControlCharactersStillFail() {
        val pack = previewGuides(root, listOf("pages.txt", "bell.txt"), { it }) {
            if (it == "pages.txt") "Page one\u000CPage two\n".byteInputStream() else "Bell\u0007".byteInputStream()
        }
        assertEquals("Ready", pack.rows[0].status)
        assertEquals("Empty or not plain text", pack.rows[1].status)
        assertEquals(1, pack.confirm(root).count)
        assertEquals("Page one\nPage two\n", File(root, "pages.txt").readText())
    }
}
