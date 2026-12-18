package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class TranscriptTest {
    private val log = ThreadLog("internal-id", listOf(
        Turn("First 🌲", "See [1]", "Model A", "Private book", "[1] alpha\n[2] beta", "timing", 2),
        Turn("Next", "Last", "Model B")), title = "Trip", project = "Private folder")

    @Test fun exportsOnlySavedDialogueByDefault() {
        val text = log.transcript().decodeToString()
        listOf("Trip", "First 🌲", "See [1]", "Model A", "Next", "Last", "Model B").forEach { assertTrue(text.contains(it)) }
        listOf("internal-id", "Private", "alpha", "beta", "timing").forEach { assertFalse(text.contains(it)) }
        assertTrue(text.indexOf("First") < text.indexOf("Next"))
    }

    @Test fun optInPreservesExactSourcesAndDoesNotChangeTheNextExport() {
        val text = log.transcript(true).decodeToString()
        assertTrue(text.contains("Private book"))
        assertTrue(text.contains("[1] alpha\n[2] beta"))
        assertFalse(log.transcript().decodeToString().contains("alpha"))
    }

    @Test fun rejectsInvalidOrOversizeFilesRatherThanTruncating() {
        for (answer in listOf("a\u0000b", "界".repeat(334000), "\uD800")) {
            assertThrows(IllegalArgumentException::class.java) {
                log.copy(turns = listOf(Turn("Q", answer, "M"))).transcript()
            }
        }
        assertThrows(IllegalArgumentException::class.java) { ThreadLog().transcript() }
    }
}
