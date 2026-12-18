package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class TextShareTest {
    private val note = Note(4, "saved body", 2)
    private val draft = "private  🌲\n public  hidden"
    private val turn = Turn("private question", " reply [1]\n", "model", "reference", "excerpt", "timing")

    @Test fun reversedSelectionOnlyWithWhitespaceIntact() {
        val end = draft.indexOf("hidden")
        val request = TextShare.selection(note, draft, end, 7)!!
        assertEquals("  🌲\n public  ", request.text)
        val sent = mutableListOf<String>()
        assertTrue(request.open(TextShare.selection(note, draft, 7, end)) { sent.add(it) })
        assertEquals(listOf(request.text), sent)
        assertEquals("saved body", note.text)
    }

    @Test fun invalidRangesNeverFallBackToTheDraft() {
        for ((a, b) in listOf(0 to 0, -1 to 1, 1 to draft.length + 1, 7 to 9, 9 to 10, 10 to 11)) {
            assertNull(TextShare.selection(null, draft, a, b))
        }
        assertNull(TextShare.selection(null, "x".repeat(MAX_LENGTH + 1), 0, 1))
        assertEquals("new", TextShare.selection(null, "new draft", 0, 3)?.text)
    }

    @Test fun answerOnlyAndSavedNoteOnly() {
        assertEquals(" reply [1]\n", TextShare.answer("chat", 0, turn)?.text)
        assertEquals("saved body", TextShare.saved(note)?.text)
    }

    @Test fun staleOrCancelledReviewsDoNotOpenAnything() {
        val review = TextShare.selection(note, draft, 0, 7)!!
        val changed = listOf(null, TextShare.selection(note, draft, 1, 7),
            TextShare.selection(note, draft + "!", 0, 7), TextShare.selection(null, draft, 0, 7),
            TextShare.selection(note.copy(revision = 3), draft, 0, 7))
        for (next in changed) assertFalse(review.open(next) { fail() })
        assertFalse(TextShare.saved(note)!!.open(TextShare.saved(note.copy(id = 8))) { fail() })
        val answer = TextShare.answer("chat", 0, turn)!!
        assertFalse(answer.open(TextShare.answer("other", 0, turn)) { fail() })
        assertFalse(answer.open(TextShare.answer("chat", 1, turn)) { fail() })
        assertFalse(answer.open(TextShare.answer("chat", 0, turn.copy(answer = "different"))) { fail() })
    }

    @Test fun exactLimitAndUnsafeInputs() {
        val limit = "🌲".repeat(MAX_LENGTH / 2)
        assertEquals(limit, TextShare.answer("id", 1, turn.copy(answer = limit))?.text)
        for (bad in listOf(limit + "!", "", "  ", "bad\u0000", "\uD800", "bad\u202Etxt", "a\u001Bb")) {
            assertNull(TextShare.answer("id", 1, turn.copy(answer = bad)))
            assertNull(TextShare.saved(note.copy(text = bad)))
        }
    }

    @Test fun chooserFailureDoesNotChangeSourceOrRetry() {
        val review = TextShare.saved(note)!!
        var attempts = 0
        assertFalse(review.open(TextShare.saved(note)) { attempts++; throw SecurityException() })
        assertEquals(1, attempts)
        assertEquals("saved body", note.text)
    }
}
