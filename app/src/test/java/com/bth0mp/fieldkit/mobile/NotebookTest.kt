package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class NotebookTest {
    @Test fun refusesBlankOrOversizedNotesRatherThanTruncating() {
        assertFalse(canSave(" \n "))
        assertTrue(canSave("x".repeat(8000)))
        assertFalse(canSave("x".repeat(8001)))
    }

    @Test fun browsingDoesNotCiteAnArbitraryLine() {
        assertNull(matchingLine("one", "  "))
    }

    @Test fun searchesLiteralPunctuationNotPatterns() {
        assertNull(matchingLine("bad", "b.d"))
        assertEquals(1, matchingLine("b.d\nb.d", "b.d"))
    }

    @Test fun findsTheOriginalLineEvenAfterBlankLines() {
        val text = "Service record\r\n\r\nUse filter K42."
        assertEquals(3, matchingLine(text, " k42 "))
    }
}
