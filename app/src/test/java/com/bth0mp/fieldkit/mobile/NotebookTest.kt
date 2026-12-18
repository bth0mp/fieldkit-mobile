package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class NotebookTest {
    @Test fun refusesBlankOrOversizedNotesRatherThanTruncating() {
        assertFalse(canSave(" \n "))
        assertTrue(canSave("x".repeat(8000)))
        assertFalse(canSave("x".repeat(8001)))
    }

    @Test fun rejectsEmbeddedNullsAndBrokenUtf16BeforeReplacingSavedText() {
        assertFalse(canSave("first\u0000hidden"))
        assertFalse(canSave("broken\uD83D"))
        assertTrue(canSave("\uD83D\uDD25".repeat(4000)))
    }

    @Test fun editAndRestoreKeepIdentityAndAdvanceEvenWhenReturningToOriginal() {
        val original = Note(9, "  old\r\nbody ")
        val edited = original.revise("x".repeat(MAX_LENGTH)) { id, revision, text ->
            assertEquals(9L, id)
            assertEquals(0L, revision)
            assertEquals(MAX_LENGTH, text.length)
            true
        }!!
        assertEquals(Note(9, "x".repeat(MAX_LENGTH), 1), edited)
        val restored = edited.revise(original.text) { _, version, _ -> version == 1L }
        assertEquals(original.copy(revision = 2), restored)
        assertNotEquals(original, restored)
    }

    @Test fun cancelledInvalidOrUnchangedEditsCannotRotateHistory() {
        val original = Note(1, "current", 5)
        for (draft in listOf(null, "", "   ", original.text, "x".repeat(MAX_LENGTH + 1))) {
            assertNull(original.revise(draft) { _, _, _ -> error("Unexpected write") })
        }
    }

    @Test fun staleAndFailedWritesNeverReturnAnUpdatedNote() {
        val original = Note(1, "saved", 3)
        assertNull(original.revise("draft") { _, revision, _ -> revision == 4L })
        assertThrows(java.io.IOException::class.java) {
            original.revise("draft") { _, _, _ -> throw java.io.IOException("full") }
        }
        assertEquals(Note(1, "saved", 3), original)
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
