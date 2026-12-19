package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class UnsavedReplyTest {
    private val turn = Turn("Where is the map?", "The map is in the kit.", "model", details = "1.2 s")
    private val log = ThreadLog(id = "chat", turns = listOf(turn))

    private fun choice() = UnsavedReply("  Where is the map? ", null, turn, log)

    @Test fun saveAgainStartsOnceWithTheSameChat() {
        val open = choice()
        assertEquals(log, open.beginSave())
        assertTrue(open.saving)
        assertNull(open.beginSave())
    }

    @Test fun discardIsRefusedWhileASaveRuns() {
        val running = choice()
        running.beginSave()
        assertFalse(running.discard())
        assertTrue(running.saving)
    }

    @Test fun failedSaveReturnsToOpenWithAReasonAndCanBeDiscarded() {
        val failed = choice()
        failed.beginSave()
        assertTrue(failed.failedAgain())
        assertFalse(failed.saving)
        assertNotNull(failed.reason)
        assertTrue(failed.discard())
    }

    @Test fun savedClosesTheChoice() {
        val done = choice()
        done.beginSave()
        assertTrue(done.saved())
        assertNull(done.beginSave())
        assertFalse(done.discard())
        assertFalse(done.failedAgain())
    }

    @Test fun discardClosesTheChoiceAndStartsNoSave() {
        val dropped = choice()
        assertTrue(dropped.discard())
        assertNull(dropped.beginSave())
        assertFalse(dropped.discard())
    }

    @Test fun onlyASaveCanFail() {
        val open = choice()
        assertFalse(open.failedAgain())
        assertNull(open.reason)
    }
}
