package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class LocalWorkTest {
    @Test fun anIdlePhoneAllowsEverything() {
        val idle = LocalWork()
        assertTrue(idle.engineFree)
        assertTrue(idle.transferFree)
        assertFalse(idle.any)
        assertNull(idle.wait)
    }

    // A download fetches a file nothing uses yet. It must not hold up a reply with the model already installed.
    @Test fun aTransferBlocksOtherTransfersButNotTheEngine() {
        val downloading = LocalWork(transfer = true)
        assertTrue(downloading.engineFree)
        assertFalse(downloading.transferFree)
        assertTrue(downloading.any)
        assertNull(downloading.wait)
    }

    @Test fun engineWorkBlocksAReplyAndATransferAndSaysWhy() {
        val cases = mapOf(
            LocalWork(image = true) to "image",
            LocalWork(dictation = true) to "Dictation",
            LocalWork(test = true) to "test",
            LocalWork(photo = true) to "photo",
            LocalWork(writing = true) to "Writing help")
        for ((work, word) in cases) {
            assertFalse(work.toString(), work.engineFree)
            assertFalse(work.toString(), work.transferFree)
            assertTrue(work.toString(), word in checkNotNull(work.wait))
        }
    }

    // Home → Chat. With a chat model installed the question goes to it at once, whatever is being fetched.
    @Test fun aDownloadOrImportDoesNotHoldUpAHomeQuestionWhenAModelIsInstalled() {
        assertNull(homeQuestionWait(reply = false, image = false, hasModel = true, importing = true, otherDownload = false))
        assertNull(homeQuestionWait(reply = false, image = false, hasModel = true, importing = false, otherDownload = true))
        assertEquals("Reply in progress",
            homeQuestionWait(reply = true, image = false, hasModel = true, importing = true, otherDownload = false))
        assertEquals("Creating an image",
            homeQuestionWait(reply = false, image = true, hasModel = true, importing = false, otherDownload = true))
    }

    // Without a model Home can wait for a catalog download and send when it is done. It cannot wait for an
    // import, or for a file from outside the catalog.
    @Test fun withoutAModelAHomeQuestionWaitsOnlyForACatalogDownload() {
        assertEquals("Import in progress",
            homeQuestionWait(reply = false, image = false, hasModel = false, importing = true, otherDownload = false))
        assertEquals("Download in progress",
            homeQuestionWait(reply = false, image = false, hasModel = false, importing = false, otherDownload = true))
        assertNull(homeQuestionWait(reply = false, image = false, hasModel = false, importing = false, otherDownload = false))
    }

    // A stopped reply, or a finished one that could not be saved, waits in a dialog for the user's choice.
    // Nothing runs then, so it must not keep the screen on. Other work still does.
    @Test fun aReplyThatWaitsForAChoiceIsNotWork() {
        assertFalse(LocalWork(reply = true).withoutWaitingReply(waiting = true).any)
        assertTrue(LocalWork(reply = true).withoutWaitingReply(waiting = false).any)
        assertTrue(LocalWork(reply = true, transfer = true).withoutWaitingReply(waiting = true).any)
    }

    // The reply has its own Stop button where Send was, so no second line is needed.
    @Test fun aRunningReplyBlocksWithoutAnExtraLine() {
        val replying = LocalWork(reply = true)
        assertFalse(replying.engineFree)
        assertFalse(replying.transferFree)
        assertNull(replying.wait)
    }
}
