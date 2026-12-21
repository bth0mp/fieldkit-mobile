package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportCopyTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = File(folder.root, "library")

    @Test fun leftoverNamesAreOnlyUnfinishedGuideCopies() {
        val names = listOf("guide-1.part", "a.zim", "guide-zz.part", "other.part", "guide-2.md", "guide.part")
        assertEquals(listOf("guide-1.part", "guide-zz.part"), leftoverImports(names))
    }

    @Test fun startupRemovesLeftoverCopiesAndKeepsFinishedFiles() {
        removeLeftoverImports(root)
        root.mkdirs()
        listOf("guide-1.part", "a.zim", "b.txt", "c.md", "guide-2.md", "other.part", "guide.part").forEach {
            File(root, it).writeText("x")
        }
        File(root, "guide-dir.part").mkdir()
        removeLeftoverImports(root)
        assertEquals(setOf("a.zim", "b.txt", "c.md", "guide-2.md", "other.part", "guide.part", "guide-dir.part"),
            root.list()!!.toSet())
    }

    @Test fun cancelStopsTheCopyWithinOneBuffer() {
        val source = ByteArray(10 * 131072) { 1 }
        val output = ByteArrayOutputStream()
        var checks = 0
        assertThrows(CancellationException::class.java) {
            copyImport(source.inputStream(), output, 10L * 131072, { if (++checks == 4) throw CancellationException() }) {}
        }
        assertEquals(3 * 131072, output.size())
    }

    @Test fun cancelledCopyLeavesNoPartialFile() {
        assertThrows(CancellationException::class.java) {
            publishGuide(root, "big.zim") { tmp ->
                tmp.outputStream().use { output ->
                    copyImport(ByteArray(3 * 131072) { 2 }.inputStream(), output, 10L * 131072, { throw CancellationException() }) {}
                }
            }
        }
        assertEquals(emptyList<String>(), root.list()!!.toList())
    }

    @Test fun progressReportsBytesCopiedUpToTheTotal() {
        val seen = mutableListOf<Long>()
        copyImport(ByteArray(3 * 1_048_576) { 3 }.inputStream(), ByteArrayOutputStream(), 4_000_000_000L, {}) { seen.add(it) }
        assertEquals(3L * 1_048_576, seen.last())
        assertTrue(seen.size >= 3)
        assertTrue(seen.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test fun overLimitCopyStillFails() {
        assertThrows(IllegalArgumentException::class.java) {
            copyImport(ByteArray(300_000) { 4 }.inputStream(), ByteArrayOutputStream(), 200_000L, {}) {}
        }
    }

    @Test fun progressTextShowsTheTotalOnlyWhenKnown() {
        assertEquals("Copying · 12.3 MB of 3.0 GB", importProgressText(12_345_678L, 3_000_000_000L))
        assertEquals("Copying · 12.3 MB", importProgressText(12_345_678L, null))
        assertEquals("Copying · 512 KB", importProgressText(512_000L, -1L))
    }

    @Test fun sizesUseDecimalUnits() {
        assertEquals("999 KB", sizeText(999_999L))
        assertEquals("1.0 MB", sizeText(1_000_000L))
        assertEquals("3.0 GB", sizeText(3_000_000_000L))
    }

    @Test fun anImportRefusedWhileOtherWorkRunsAlwaysSaysWhy() {
        assertEquals("An import is already running.", busyImportText(true))
        assertEquals("Another task is running. Try again when it ends.", busyImportText(false))
    }
}
