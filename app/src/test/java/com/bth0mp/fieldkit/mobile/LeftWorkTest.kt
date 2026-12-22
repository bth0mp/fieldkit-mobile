package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class LeftWorkTest {
    @Test fun nothingPausedShowsNothing() {
        assertEquals(emptyList<String>(), leftLines(null, null))
    }

    @Test fun aPausedDownloadIsNamedAndTheReasonIsGiven() {
        val lines = leftLines("SmolLM2 360M", null)
        assertEquals(2, lines.size)
        assertEquals("Download paused: SmolLM2 360M. The part already saved is kept.", lines[0])
        assertTrue(lines[1], "only while Fieldkit is on screen" in lines[1])
        assertTrue(lines[1], "locking the phone" in lines[1])
    }

    @Test fun aPausedIndexBuildIsNamedAfterTheDownload() {
        val lines = leftLines("SmolLM2 360M", "wikipedia_en_medicine.zim")
        assertEquals(3, lines.size)
        assertEquals("Index build paused: wikipedia_en_medicine.zim. The articles already indexed are kept.", lines[1])
        assertEquals(leftLines("SmolLM2 360M", null).last(), lines[2])
    }

    @Test fun aPausedGuideDownloadIsNamedToo() {
        val lines = leftLines(null, null, "Emergency Water")
        assertEquals("Download paused: Emergency Water. The part already saved is kept.", lines[0])
        assertEquals(leftLines("SmolLM2 360M", null).last(), lines[1])
    }

    // The page and a panel on it can both ask for the screen to stay on. It is released by the last one only.
    @Test fun theScreenIsReleasedWhenTheLastHolderLetsGo() {
        val holds = ScreenHolds<String>()
        assertTrue(holds.take("window"))
        assertFalse(holds.take("window"))
        assertFalse(holds.release("window"))
        assertTrue(holds.release("window"))
        assertTrue(holds.take("window"))
        assertTrue(holds.take("dialog"))
        assertTrue(holds.release("dialog"))
    }

    @Test fun anIndexBuildAloneGivesTheSameReason() {
        val lines = leftLines(null, "survival.zim")
        assertEquals(2, lines.size)
        assertTrue(lines[0], lines[0].startsWith("Index build paused: survival.zim."))
    }
}
