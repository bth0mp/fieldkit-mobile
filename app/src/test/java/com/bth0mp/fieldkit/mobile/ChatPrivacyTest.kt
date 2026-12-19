package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ChatPrivacyTest {
    @Test fun onlyATemporaryChatAsksAndroidToBlockScreenshotsAndRecording() {
        assertTrue(captureBlocked(temporary = true))
        assertFalse(captureBlocked(temporary = false))
    }
}
