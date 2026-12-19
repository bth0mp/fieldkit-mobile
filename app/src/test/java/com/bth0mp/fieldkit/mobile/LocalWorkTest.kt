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

    // The reply has its own Stop button where Send was, so no second line is needed.
    @Test fun aRunningReplyBlocksWithoutAnExtraLine() {
        val replying = LocalWork(reply = true)
        assertFalse(replying.engineFree)
        assertFalse(replying.transferFree)
        assertNull(replying.wait)
    }
}
