package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScanSourceTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun onlyTheCopyOfTheCurrentDraftIsKept() {
        val kept = temp.newFile("kept.img")
        val stale = temp.newFile("stale.img")
        assertEquals(listOf(stale), scanSourceGarbage(listOf(kept, stale), kept))
        assertEquals(listOf(kept, stale), scanSourceGarbage(listOf(kept, stale), null))
    }

    @Test fun cleaningDeletesOnlyTheStaleCopiesOnDisk() {
        val folder = temp.newFolder("scan-source")
        val kept = File(folder, "kept.img").apply { writeText("photo") }
        val stale = File(folder, "stale.img").apply { writeText("photo with location") }
        cleanScanSources(folder, kept)
        assertTrue(kept.exists())
        assertFalse(stale.exists())
        cleanScanSources(folder, null)
        assertFalse(kept.exists())
        assertTrue(folder.isDirectory)
    }
}
