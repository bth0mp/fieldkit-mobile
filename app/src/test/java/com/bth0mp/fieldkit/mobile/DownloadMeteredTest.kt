package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class DownloadMeteredTest {
    @Test fun aMeteredConnectionNeedsOneAnswerPerBatch() {
        assertTrue(needsMeteredAnswer(metered = true, approved = false))
        assertFalse(needsMeteredAnswer(metered = true, approved = true))
    }

    @Test fun anUnmeteredOrUnreadableConnectionNeverBlocksADownload() {
        assertFalse(needsMeteredAnswer(metered = false, approved = false))
        assertFalse(needsMeteredAnswer(metered = null, approved = false))
    }

    @Test fun theQuestionNamesTheSizeStillToDownload() {
        assertEquals("143 MB", meteredSizeLabel(142_819_328L))
        assertEquals("0 MB", meteredSizeLabel(0L))
    }
}
