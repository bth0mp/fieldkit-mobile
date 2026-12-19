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
}
