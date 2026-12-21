package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SelectionReviewTest {
    @Test fun acceptsOnlyBoundedPlainSelectionsWithoutTruncation() {
        for (text in listOf(null, "  ", "x\u0000", "\uD800", "x\u202Ey", "x".repeat(WRITING_LIMIT + 1))) {
            assertNull(SelectionReview.open(text, false, "editor"))
        }
        val text = "x".repeat(WRITING_LIMIT)
        assertEquals(text, SelectionReview.open(StringBuilder(text), false, "editor")!!.request.original)
    }

    @Test fun aHeldReviewAndSuggestionAreDroppedWhenTheHolderIsCleared() {
        val hold = SelectionHold()
        hold.review = requireNotNull(SelectionReview.open("draft", true, "editor"))
        hold.preview = WritingEdit(WritingRequest(null, "draft"), "Draft.", "Draft.")
        hold.release()
        assertNull(hold.review)
        assertNull(hold.preview)
    }

    @Test fun readOnlyOrUnknownCallerCanPreviewButNeverReturn() = runBlocking {
        for ((flag, caller) in listOf(true to "editor", null to "editor", false to null)) {
            val review = SelectionReview.open("draft", flag, caller)!!
            val edit = review.request.suggest(WritingAction.Correct, false) { _, _ -> "Draft." }
            assertFalse(review.writable)
            assertNull(review.result(edit))
        }
    }

    @Test fun onlyThisRequestsReviewedReplacementCanLeave() = runBlocking {
        val review = SelectionReview.open("  hello\n", false, "editor")!!
        assertTrue(review.writable)
        assertNull(review.result(null))
        val stale = WritingRequest(null, review.request.original).suggest(WritingAction.Formal, false) { _, _ -> "Greetings" }
        assertNull(review.result(stale))
        val hidden = review.request.suggest(WritingAction.Formal, false) { _, _ -> "Greetings\u202E!" }
        assertNull(review.result(hidden))
        val edit = review.request.suggest(WritingAction.Formal, false) { _, _ -> "Greetings" }
        assertEquals("  Greetings\n", review.result(edit))
    }

    @Test fun concurrentWorkBlockedUntilCancellationUnwinds() = runBlocking {
        val gate = SelectionGate()
        var busy = true
        val idle = { !busy }
        gate.register(idle)
        assertFalse(gate.available)
        busy = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) { gate.runExclusive { awaitCancellation() } }
        assertTrue(gate.running)
        assertFalse(gate.available)
        assertTrue(runCatching { gate.runExclusive { Unit } }.isFailure)
        job.cancelAndJoin()
        busy = true
        gate.unregister(idle)
        assertTrue(gate.available)
        assertTrue(runCatching { gate.runExclusive<Unit> { error("failed") } }.isFailure)
        assertFalse(gate.running)
        assertEquals("ok", gate.runExclusive { "ok" })
    }

    @Test fun aRotationKeepsTheSelectionButARestoreAfterProcessDeathDoesNot() {
        assertTrue(keepsSelection(restored = false, held = false))
        assertTrue(keepsSelection(restored = true, held = true))
        assertFalse(keepsSelection(restored = true, held = false))
    }

    @Test fun aStopEndsTheSessionUnlessTheActivityIsRotating() {
        assertTrue(endsOnStop(finishing = false, changingConfigurations = false))
        assertFalse(endsOnStop(finishing = false, changingConfigurations = true))
        assertFalse(endsOnStop(finishing = true, changingConfigurations = false))
    }
}
