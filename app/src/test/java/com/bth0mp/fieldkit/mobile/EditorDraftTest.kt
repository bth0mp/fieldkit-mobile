package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class EditorDraftTest {
    private val note = Note(8, "first", 3)
    private val saved = EditorDraft(8, 3, "  unfinished\n🌲 ")

    @Test fun reopenOnlyIntoIdleEditorWithMatchingRevision() {
        val pinned = note.copy(pinned = true)
        assertEquals(pinned, saved.resume(listOf(pinned), null)?.target)
        assertEquals(saved.body, saved.resume(listOf(note), null)?.body)
        assertNull(saved.resume(listOf(note), ""))
        assertNull(saved.resume(listOf(note), "live"))
    }

    @Test fun staleOrMissingNeverTargetsOriginal() {
        for (notes in listOf(emptyList(), listOf(note.copy(revision = 4)), listOf(note.copy(id = 9)))) {
            assertNull(saved.resume(notes, null))
            assertNull(saved.resume(notes, null, asCopy = true)?.target)
            assertEquals(saved.body, saved.resume(notes, null, asCopy = true)?.body)
        }
    }

    @Test fun fullNotebookAllowsEditsButNotNewCopies() {
        val full = (1L..100L).map { note.copy(id = it) }
        assertEquals(note, saved.resume(full, null)?.target)
        assertNull(saved.resume(full, null, asCopy = true))
        val fresh = EditorDraft(null, 0, "new")
        assertNull(fresh.resume(full, null))
        assertEquals("new", fresh.resume(emptyList(), null)?.body)
    }

    @Test fun invalidCancelledOrUnchangedNeverWrites() {
        for (text in listOf(null, " ", note.text, "\u0000!", "\uD800", "a".repeat(MAX_LENGTH + 1))) {
            assertNull(keepEditorDraft(note, text) { error("unexpected write") })
        }
        assertNull(saved.copy(body = "").resume(listOf(note), null))
        assertEquals(MAX_LENGTH, keepEditorDraft(null, "a".repeat(MAX_LENGTH)) { true }?.body?.length)
    }

    @Test fun failedWriteDoesNotReportReplacement() {
        var slot = saved
        assertNull(keepEditorDraft(note, "later") { false })
        assertThrows(IOException::class.java) { keepEditorDraft(note, "later") { throw IOException("full") } }
        assertEquals(saved, slot)
        assertEquals(EditorDraft(8, 3, "later"), keepEditorDraft(note, "later") { slot = it; true })
        assertEquals("later", slot.body)
    }
}
