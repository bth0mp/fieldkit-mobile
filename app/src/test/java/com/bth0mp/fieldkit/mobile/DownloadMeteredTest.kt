package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class DownloadMeteredTest {
    // The rule only. That it is asked once per batch is wiring in ChatModel.downloadBatch, which no test here reaches.
    @Test fun aMeteredConnectionNeedsAnAnswerUntilItIsApproved() {
        assertTrue(needsMeteredAnswer(metered = true, approved = false))
        assertFalse(needsMeteredAnswer(metered = true, approved = true))
    }

    @Test fun anUnmeteredOrUnreadableConnectionNeverBlocksADownload() {
        assertFalse(needsMeteredAnswer(metered = false, approved = false))
        assertFalse(needsMeteredAnswer(metered = null, approved = false))
    }

    // Home, the first question and Offline setup start downloads too. The question is drawn with the sheets
    // every page shares. Drawn on the Models page alone, a download started elsewhere waited unseen.
    @Test fun theQuestionIsDrawnOnEveryPage() {
        val folder = java.io.File("src/main/java/com/bth0mp/fieldkit/mobile")
        val shared = java.io.File(folder, "ChatScreen.kt").readText().substringAfter("fun ChatSheets(").substringBefore("\n}\n")
        assertTrue(shared.contains("MeteredQuestion(vm)"))
        assertFalse(java.io.File(folder, "ModelBrowser.kt").readText().contains("meteredAsk"))
    }

    @Test fun theQuestionNamesTheSizeStillToDownload() {
        assertEquals("143 MB", megabyteLabel(142_819_328L))
        assertEquals("0 MB", megabyteLabel(0L))
    }
}
