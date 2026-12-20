package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// The message being written in Chats, or a sent question that has no reply yet. It reaches storage only
// while Home draft recovery is on. That feature's file is the switch.
class UnsentMessageTest {
    @get:Rule val folder = TemporaryFolder()
    private val switch get() = File(folder.root, DRAFTS_FILE)
    private val copy get() = unsentFile(switch)
    private fun unsent() = UnsentMessage(switch)
    private fun recoveryOn() = DraftFile(switch).save(null, emptyMap())

    @Test fun nothingIsWrittenWhileDraftRecoveryIsOff() {
        unsent().keep("Where is the north gate?")
        assertFalse(copy.exists())
        assertNull(unsent().take())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun withRecoveryOnTheMessageComesBackAfterARestart() {
        recoveryOn()
        unsent().keep("Where is the north gate?")
        assertEquals("Where is the north gate?", unsent().take())
        unsent().keep("Where is the north gate, and when does it open? 🚲")
        assertEquals("Where is the north gate, and when does it open? 🚲", unsent().take())
        // Only the switch and the one copy are left: no temporary file.
        assertEquals(setOf(switch.name, copy.name), folder.root.list()!!.toSet())
    }

    @Test fun aSentOrClearedMessageLeavesNoCopy() {
        recoveryOn()
        unsent().keep("Where is the north gate?")
        unsent().keep("")
        assertFalse(copy.exists())
        unsent().keep("Draft")
        unsent().keep("  \n ")
        assertFalse(copy.exists())
        assertNull(unsent().take())
    }

    @Test fun turningRecoveryOffRemovesTheCopy() {
        val saved = recoveryOn()
        unsent().keep("Where is the north gate?")
        DraftFile(switch).erase(saved)
        assertFalse(switch.exists())
        assertFalse("Turn off and erase removes this copy too", copy.exists())
        // A copy that an older state left behind is never handed back, and goes at the next look.
        copy.writeText("left behind")
        assertNull(unsent().take())
        assertFalse(copy.exists())
        copy.writeText("left behind")
        unsent().keep("new text")
        assertFalse(copy.exists())
    }

    // Turn off and erase while a keep is half done: the keep has seen the switch and has not moved its file into
    // place yet. The erase has to wait for it, or the message is written after the erase, with recovery off.
    @Test fun turnOffAndEraseWaitsForAKeepThatIsHalfDone() {
        val saved = recoveryOn()
        val drafts = DraftFile(switch)
        val erased = java.util.concurrent.FutureTask { drafts.erase(saved) }
        val timeout = java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
        val erase = Thread(erased, "erase drafts").apply { isDaemon = true }
        var waitedForKeep = false
        val keeping = UnsentMessage(switch) { stream ->
            stream.fd.sync()
            erase.start()
            // Wait for contention in erase itself. A slow start, a blocked file operation or a timeout
            // is not evidence that the writer and the eraser share the recovery lock.
            val start = System.nanoTime()
            while (!erased.isDone && System.nanoTime() - start < timeout) {
                if (erase.state == Thread.State.BLOCKED) {
                    val frame = erase.stackTrace.firstOrNull()
                    if (frame?.className == DraftFile::class.java.name && frame.methodName == "erase") {
                        waitedForKeep = Thread.holdsLock(recoveryFiles)
                        break
                    }
                }
                erase.join(10)
            }
        }
        keeping.keep("Where is the north gate?")
        erased.get(10, java.util.concurrent.TimeUnit.SECONDS) // Propagate errors on the erase thread.
        assertTrue("erase never waited for the keep on the recovery lock", waitedForKeep)
        assertFalse(switch.exists())
        assertFalse("the message was written after Turn off and erase", copy.exists())
        assertEquals(emptyList<String>(), folder.root.list()!!.toList())
    }

    @Test fun textOverTheLimitLeavesTheLastGoodCopy() {
        recoveryOn()
        unsent().keep("short")
        unsent().keep("x".repeat(1501))
        assertEquals("short", unsent().take())
        unsent().keep("x".repeat(1500))
        assertEquals(1500, unsent().take()!!.length)
    }

    @Test fun aCopyThatCannotBeReadIsNotHandedBack() {
        recoveryOn()
        copy.writeBytes(byteArrayOf(0xC3.toByte(), 0x28))
        assertNull(unsent().take())
        copy.writeBytes(ByteArray(20_000) { 'a'.code.toByte() })
        assertNull(unsent().take())
        copy.writeText("")
        assertNull(unsent().take())
    }

    // The copy is written when the app is left. Emptying the field removes it at once: text the user deleted
    // must not come back if Android ends the app before the next leave.
    @Test fun emptyingTheFieldRemovesTheCopyAtOnceAndTypingWaitsForTheNextLeave() {
        assertTrue(emptiesMessage("Where is the north gate?", ""))
        assertTrue(emptiesMessage("a", " \n"))
        assertFalse(emptiesMessage("", "a"))
        assertFalse(emptiesMessage("a", "ab"))
        assertFalse(emptiesMessage("", ""))
        assertFalse(emptiesMessage(" ", ""))
    }

    // A temporary chat is never written to storage: its text is not even passed on.
    @Test fun theTextToKeepIsTheFieldOrTheQuestionWithoutAReplyAndNeverATemporaryChat() {
        assertEquals("typing", unsentText(temporary = false, draft = "typing", pending = ""))
        assertEquals("sent, no reply yet", unsentText(temporary = false, draft = "", pending = "sent, no reply yet"))
        assertEquals("typing", unsentText(temporary = false, draft = "typing", pending = "sent"))
        assertEquals("", unsentText(temporary = false, draft = "", pending = ""))
        assertEquals("", unsentText(temporary = true, draft = "private", pending = "private question"))
    }
}
