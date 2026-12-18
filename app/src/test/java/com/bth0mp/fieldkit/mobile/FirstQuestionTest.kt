package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class FirstQuestionTest {
    private val model = ggufChat.first()
    private val guide = Passage("Manual", "Original passage")
    private val home = HomeComposer().apply { input = "Why?"; attach(guide) }

    @Test fun waitThroughFailureThenSendCurrentDraftOnceOnlyToChosenFile() {
        assertTrue(home.waitFor(model))
        assertFalse(home.waitFor(ggufChat.last()))
        for (other in listOf(null, ggufChat.last(), model.copy(sha = "different"))) {
            assertFalse(home.deliver(model, other) { _, _ -> error("Wrong model") })
        }
        assertFalse(home.deliver(model, model) { _, _ -> false })
        assertEquals("Why?", home.input)
        assertEquals(guide, home.attachment)
        assertEquals(model, home.waitingFor)
        home.input = "How?"
        assertTrue(home.deliver(model, model) { text, source ->
            assertEquals("How?", text)
            assertEquals(guide, source)
            true
        })
        assertNull(home.waitingFor)
        assertNull(home.attachment)
        assertEquals("", home.input)
        assertFalse(home.deliver(model, model) { _, _ -> error("Duplicate") })
    }

    @Test fun cancellationLeavesQuestionAndSourceAndRejectsStaleAction() {
        assertTrue(home.waitFor(model))
        home.cancelWait()
        assertEquals("Why?", home.input)
        assertEquals(guide, home.attachment)
        assertTrue(home.waitFor(ggufChat.last()))
        assertFalse(home.deliver(model, model) { _, _ -> error("Cancelled") })
        assertNull(HomeComposer().waitingFor)
    }

    @Test fun retryIsOnlyForTheMissingChosenFileWithEnoughResources() {
        val capacity = Capacity(8_000_000_000, 5_000_000_000, 2_000_000_000, false)
        home.waitFor(model)
        assertFalse(home.canRetry(model, capacity.copy(low = true), emptySet()))
        assertFalse(home.canRetry(model, capacity.copy(disk = 0), emptySet()))
        assertFalse(home.canRetry(model, capacity, setOf(model.sha)))
        assertFalse(home.canRetry(ggufChat.last(), capacity, emptySet()))
        assertTrue(home.canRetry(model, capacity, emptySet()))
        home.cancelWait()
        assertFalse(home.canRetry(model, capacity, emptySet()))
        assertEquals("Why?", home.input)
        assertEquals(guide, home.attachment)
    }

    @Test fun otherModesAndInvalidEditsCannotSend() {
        assertFalse(home.waitFor(voiceModel))
        assertFalse(home.waitFor(model.copy(file = "other.gguf")))
        assertTrue(home.waitFor(model))
        home.mode = HomeMode.Note
        home.input = "Note"
        assertFalse(home.deliver(model, model) { _, _ -> error("Wrong mode") })
        home.consume()
        home.mode = HomeMode.Chat
        for (text in listOf(" ", "x".repeat(1501))) {
            home.input = text
            assertFalse(home.deliver(model, model) { _, _ -> error("Invalid") })
        }
        assertEquals(model, home.waitingFor)
        assertEquals(guide, home.attachment)
    }
}
