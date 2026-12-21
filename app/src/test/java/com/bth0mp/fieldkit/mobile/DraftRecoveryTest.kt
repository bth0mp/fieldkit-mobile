package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DraftRecoveryTest {
    @get:Rule val folder = TemporaryFolder()
    private val file get() = File(folder.root, "home")

    @Test fun restartRequiresConsentAndNeverRestoresEvidence() = runBlocking {
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.load().join()
        home.input = "Where?"
        home.attach(Passage("Secret", "Excerpt"))
        assertFalse(file.exists())
        session.enable().join()
        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains("Excerpt"))
        val fresh = HomeComposer()
        val next = DraftRecovery(fresh, DraftFile(file), this)
        next.load().join()
        assertEquals("", fresh.input)
        assertEquals("Where?", next.pending[HomeMode.Chat])
        assertTrue(next.restore(HomeMode.Chat, "Where?"))
        assertEquals("Where?", fresh.input)
        assertNull(fresh.attachment)
        assertTrue(next.pending.isEmpty())
    }

    @Test fun autosaveTracksEveryModeAndRemovesConsumedText() = runBlocking {
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        val texts = HomeMode.entries.associateWith { "🚲".repeat(it.limit / 2) }
        texts.forEach { (tab, value) -> home.mode = tab; home.input = value }
        session.settle()
        assertEquals(texts, DraftFile(file).read()!!.texts)
        home.mode = HomeMode.Chat
        home.consume()
        home.mode = HomeMode.Image
        home.input = ""
        session.settle()
        assertEquals(texts - HomeMode.Chat - HomeMode.Image, DraftFile(file).read()!!.texts)
    }

    @Test fun pendingProtectsBothDraftsAndRestoreRejectsChangedPreviewOrGuide() = runBlocking {
        val saved = DraftFile(file).save(null, mapOf(HomeMode.Chat to "original", HomeMode.Image to "sun"))
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.load().join()
        assertFalse(session.restore(HomeMode.Chat, "other"))
        home.attach(Passage("Book", "Body"))
        assertFalse(session.restore(HomeMode.Chat, "original"))
        home.attach(null)
        home.input = "new"
        assertFalse(session.restore(HomeMode.Chat, "original"))
        session.settle()
        assertEquals(saved, DraftFile(file).read())
        session.discard(HomeMode.Chat, "original").join()
        session.settle()
        assertEquals("new", home.input)
        assertEquals(mapOf(HomeMode.Chat to "new", HomeMode.Image to "sun"), DraftFile(file).read()!!.texts)
        assertTrue(session.restore(HomeMode.Image, "sun"))
        assertEquals(HomeMode.Image, home.mode)
    }

    @Test fun oversizedOrMalformedInputDoesNotDestroyLastGoodDraft() = runBlocking {
        val home = HomeComposer().apply { input = "keep" }
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        home.input = "a".repeat(HomeMode.Chat.limit + 1)
        home.mode = HomeMode.Note
        home.input = "\uD83D"
        session.settle()
        assertEquals(listOf(HomeMode.Chat, HomeMode.Note), session.invalid)
        assertEquals(mapOf(HomeMode.Chat to "keep"), DraftFile(file).read()!!.texts)
    }

    @Test fun disablingCancelsPendingWritesWithoutClearingCurrentInput() = runBlocking {
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        val before = DraftFile(file).read()!!
        home.input = "not saved"
        session.disable().join()
        assertFalse(session.enabled)
        assertEquals("not saved", home.input)
        assertThrows(IllegalStateException::class.java) { DraftFile(file).save(before, emptyMap()) }
        home.input += "!"
        assertFalse(session.saving)
        assertFalse(file.exists())
    }

    // The unsent Chats message is kept under the same switch, so Turn off and erase removes it too.
    @Test fun turningOffRemovesTheUnsentMessageToo() = runBlocking {
        val home = HomeComposer().apply { input = "first" }
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        UnsentMessage(file).keep("not sent yet")
        assertTrue(unsentFile(file).isFile)
        session.disable().join()
        assertFalse(session.enabled)
        assertFalse(file.exists())
        assertFalse(unsentFile(file).exists())
    }

    // The message file goes first and the Home file last. A failure then leaves the copy that a retry checks.
    @Test fun anEraseThatFailsPartWayCanBeRetried() = runBlocking {
        val home = HomeComposer().apply { input = "first" }
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        val message = unsentFile(file)
        assertTrue(message.mkdir())
        val obstruction = File(message, "obstruction").apply { writeText("busy") }
        session.disable().join()
        assertTrue(session.failed)
        assertTrue("still on: the switch must not say the text is gone", session.enabled)
        assertTrue("the Home copy is still there for the retry to check", file.exists())
        assertTrue(obstruction.delete() && message.delete())
        session.disable().join()
        assertFalse(session.failed)
        assertFalse(session.enabled)
        assertFalse(file.exists())
    }

    @Test fun staleSessionCannotOverwriteOrEraseNewerCopy() = runBlocking {
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        val store = DraftFile(file)
        val changed = store.save(store.read(), mapOf(HomeMode.Image to "updated"))
        home.input = "mine"
        session.settle()
        assertTrue(session.failed)
        session.disable().join()
        assertTrue(session.failed)
        assertEquals(changed, store.read())
        assertEquals("mine", home.input)
    }

    @Test fun unreadableCopyIsNotSilentlyReplaced() = runBlocking {
        file.writeText("broken")
        val home = HomeComposer()
        val session = DraftRecovery(home, DraftFile(file), this)
        session.load().join()
        assertTrue(session.failed)
        home.input = "keep here"
        assertEquals("broken", file.readText())
        session.disable().join()
        assertFalse(session.failed)
        assertFalse(file.exists())
        assertEquals("keep here", home.input)
    }

    @Test fun failedWriteKeepsCommittedCopyAndDoesNotClaimSuccess() = runBlocking {
        val home = HomeComposer().apply { input = "first" }
        val session = DraftRecovery(home, DraftFile(file), this)
        session.enable().join()
        val bytes = file.readBytes()
        val blocked = File(folder.root, "home.tmp")
        assertTrue(blocked.mkdir())
        File(blocked, "obstruction").writeText("busy")
        home.input = "second"
        session.settle()
        assertTrue(session.failed)
        assertEquals("second", home.input)
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test fun changesDuringInitialLoadAreSavedOnlyForFreeSlots() = runBlocking {
        val home = HomeComposer()
        val store = DraftFile(file)
        store.save(null, mapOf(HomeMode.Chat to "older"))
        val session = DraftRecovery(home, store, this)
        val load = session.load()
        home.input = "newer"
        home.mode = HomeMode.Note
        home.input = "also new"
        load.join()
        session.settle()
        assertEquals(mapOf(HomeMode.Chat to "older", HomeMode.Note to "also new"), store.read()!!.texts)
        assertEquals("newer", home.text(HomeMode.Chat))
        session.discard(HomeMode.Chat, "older").join()
        assertEquals("newer", store.read()!!.texts[HomeMode.Chat])
    }

    @Test fun newCopyIsWrittenAndSyncedBeforeItReplacesTheOldOne() {
        val first = DraftFile(file).save(null, mapOf(HomeMode.Chat to "first"))
        val before = file.readBytes()
        var syncs = 0
        DraftFile(file) { stream ->
            syncs++
            assertArrayEquals(before, file.readBytes())
            assertTrue(stream.channel.size() > 0)
            stream.fd.sync()
        }.save(first, mapOf(HomeMode.Chat to "second"))
        assertEquals(1, syncs)
        assertEquals("second", DraftFile(file).read()!!.texts[HomeMode.Chat])
    }

    private suspend fun DraftRecovery.settle() = kotlinx.coroutines.withTimeout(5000) {
        while (saving) kotlinx.coroutines.delay(10)
    }
}
