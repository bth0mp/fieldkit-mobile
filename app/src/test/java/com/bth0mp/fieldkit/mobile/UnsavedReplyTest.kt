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

    // The dialog draws from these two values. Kept in plain fields they change without the dialog being drawn
    // again, so a failed Save again showed no reason and looked as if nothing had happened.
    @Test fun theDialogIsDrawnAgainWhenASaveStartsOrFails() {
        val open = choice()
        fun changesSeen(read: () -> Any?, change: () -> Unit): Boolean {
            val seen = HashSet<Any>()
            androidx.compose.runtime.snapshots.Snapshot.observe(readObserver = { seen += it }) { read() }
            var changed = false
            val handle = androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { objects, _ ->
                if (objects.any { it in seen }) changed = true
            }
            try {
                change()
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            } finally { handle.dispose() }
            return changed
        }
        assertTrue(changesSeen({ open.saving }) { open.beginSave() })
        assertTrue(changesSeen({ open.reason }) { open.failedAgain() })
    }

    @Test fun onlyASaveCanFail() {
        val open = choice()
        assertFalse(open.failedAgain())
        assertNull(open.reason)
    }

    // The button that stands where Send was. A reply that waits in the Reply not saved dialog is not stopping.
    @Test fun theButtonUnderAnUnsavedReplySaysNotSaved() {
        assertEquals("Reply not saved", replyButtonLabel(canStop = false, saving = false, stopped = false, unsaved = true))
        assertEquals("Saving…", replyButtonLabel(canStop = false, saving = true, stopped = false, unsaved = true))
        assertEquals("Stop", replyButtonLabel(canStop = true, saving = false, stopped = false, unsaved = false))
        assertEquals("Reply stopped", replyButtonLabel(canStop = false, saving = false, stopped = true, unsaved = false))
        assertEquals("Stopping…", replyButtonLabel(canStop = false, saving = false, stopped = false, unsaved = false))
    }
}
