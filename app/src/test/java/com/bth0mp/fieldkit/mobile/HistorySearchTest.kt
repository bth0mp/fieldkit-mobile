package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class HistorySearchTest {
    private val first = ThreadLog("one", listOf(Turn("How?", "Try the lever", "M"),
        Turn("Where is the key?", "Behind the clock", "M", "Guide 7", "Lift the brass frame")))
    private val second = ThreadLog("two", listOf(Turn("Clock repair", "See page 3", "M")))
    private val saved = listOf(second, first, ThreadLog("empty"))

    @Test fun findsQuestionsAndAnswersBeyondTheOpeningLine() {
        val hits = searchTurns(saved, "  cLocK ").toList()
        assertEquals(listOf("two", "one"), hits.map { it.log.id })
        assertEquals(listOf(0, 1), hits.map { it.index })
        assertEquals(listOf("Question", "Answer"), hits.map { it.field })
        assertTrue(hits.last().preview.contains("Behind the clock"))
        assertTrue(searchTurns(saved, "lost").none())
        assertEquals(1, searchTurns(saved, "key?").single().index)
    }
    @Test fun searchesSavedEvidenceAndKeepsOneHitPerTurn() {
        assertEquals("Source", searchTurns(saved, "Guide 7").single().field)
        assertEquals("Passage", searchTurns(saved, "brass").single().field)
        assertEquals(2, searchTurns(listOf(first), "the").count())
        assertFalse(searchTurns(saved, "  ").any())
    }
    @Test fun boundsLongPreviewsAroundTheLiteralMatch() {
        val log = ThreadLog("three", listOf(Turn("Test", "x".repeat(800) + "[GPS]" + "y".repeat(800), "M")))
        val hit = searchTurns(listOf(log), "[GPS]").single()
        assertTrue(hit.preview.contains("[GPS]"))
        assertTrue(hit.preview.length <= 140)
    }
}
