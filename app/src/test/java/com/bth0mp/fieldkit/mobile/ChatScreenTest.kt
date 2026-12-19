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

    @Test fun aReplyIsAnnouncedOnceWhenItFinishesAndNotWhileItStreamsOrStops() {
        assertFalse(replyReady(started = null, now = 4, stopped = false))
        assertFalse(replyReady(started = 3, now = 3, stopped = false))
        assertTrue(replyReady(started = 3, now = 4, stopped = false))
        assertFalse(replyReady(started = 3, now = 4, stopped = true))
    }
}
