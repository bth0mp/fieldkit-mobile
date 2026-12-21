package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ChatPrivacyTest {
    @Test fun onlyATemporaryChatAsksAndroidToBlockScreenshotsAndRecording() {
        assertTrue(captureBlocked(temporary = true))
        assertFalse(captureBlocked(temporary = false))
    }

    @Test fun aTemporaryChatClaimsTheScreenFlagOnlyWhenNoOtherScreenSetIt() {
        assertTrue(claimsCapture(temporary = true, alreadySecure = false))
        assertFalse(claimsCapture(temporary = true, alreadySecure = true))
        assertFalse(claimsCapture(temporary = false, alreadySecure = false))
    }

    @Test fun copiedAnswersAreMarkedSensitiveFromAndroid13Only() {
        assertFalse(sensitiveClip(sdk = 32))
        assertTrue(sensitiveClip(sdk = 33))
        assertTrue(sensitiveClip(sdk = 34))
    }
}
