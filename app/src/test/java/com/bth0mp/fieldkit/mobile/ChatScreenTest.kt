package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ChatScreenTest {
    @Test fun theMessageFieldShowsFourLinesWhenTheKeyboardIsOpenOrTypeIsLarge() {
        assertEquals(3, composerLines(compact = false, keyboardOrLargeType = false))
        assertEquals(1, composerLines(compact = true, keyboardOrLargeType = false))
        assertEquals(4, composerLines(compact = false, keyboardOrLargeType = true))
        assertEquals(4, composerLines(compact = true, keyboardOrLargeType = true))
    }

    @Test fun replySettingsShowOnlyWhenOpenedWithAHolder() {
        assertTrue(showsReplySettings(open = true, holder = Any()))
        assertFalse(showsReplySettings(open = true, holder = null))
        assertFalse(showsReplySettings(open = false, holder = Any()))
    }

    @Test fun aNormalReplyIsAnnouncedOnceAndStreamedWordsAreNot() {
        var state = ReplyAnnounce()
        repeat(50) { state = announceStep(state, "a", busy = true, turns = 2, stopWaiting = false).state }
        val done = announceStep(state, "a", busy = false, turns = 3, stopWaiting = false)
        assertTrue(done.announce)
        assertFalse(announceStep(done.state, "a", busy = false, turns = 3, stopWaiting = false).announce)
    }

    @Test fun stopThenDiscardAnnouncesNothingAndForgetsTheRun() {
        val running = announceStep(ReplyAnnounce(), "a", busy = true, turns = 2, stopWaiting = false).state
        val stopped = announceStep(running, "a", busy = true, turns = 2, stopWaiting = true)
        assertFalse(stopped.announce)
        val discarded = announceStep(stopped.state, "a", busy = false, turns = 2, stopWaiting = false)
        assertFalse(discarded.announce)
        assertNull(discarded.state.started)
    }

    @Test fun stopThenKeepAnnouncesTheKeptReplyOnce() {
        val running = announceStep(ReplyAnnounce(), "a", busy = true, turns = 2, stopWaiting = false).state
        val stopped = announceStep(running, "a", busy = true, turns = 2, stopWaiting = true)
        assertFalse(stopped.announce)
        val kept = announceStep(stopped.state, "a", busy = false, turns = 3, stopWaiting = false)
        assertTrue(kept.announce)
        assertFalse(announceStep(kept.state, "a", busy = false, turns = 3, stopWaiting = false).announce)
    }

    @Test fun switchingChatsForgetsTheRunAndAReplyInAShorterChatIsAnnounced() {
        val running = announceStep(ReplyAnnounce(), "a", busy = true, turns = 2, stopWaiting = false).state
        val other = announceStep(running, "b", busy = false, turns = 5, stopWaiting = false)
        assertFalse(other.announce)
        assertNull(other.state.started)
        val fresh = announceStep(running, "b", busy = true, turns = 1, stopWaiting = false).state
        assertTrue(announceStep(fresh, "b", busy = false, turns = 2, stopWaiting = false).announce)
    }

    @Test fun aReplyIsAnnouncedOnceWhenItFinishesAndNotWhileItStreamsOrStops() {
        assertFalse(replyReady(started = null, now = 4, stopped = false))
        assertFalse(replyReady(started = 3, now = 3, stopped = false))
        assertTrue(replyReady(started = 3, now = 4, stopped = false))
        assertFalse(replyReady(started = 3, now = 4, stopped = true))
    }
}
