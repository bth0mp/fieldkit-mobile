package com.bth0mp.fieldkit.mobile

import java.io.EOFException
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatShelfTest {
    @get:Rule val folder = TemporaryFolder()

    private fun savedChat(answer: String) = """[{"q":"Where?","a":"$answer","m":"model"}]"""

    @Test fun validUnicodeIncludingAStoredReplacementCharacterSurvives() {
        val text = savedChat("Café 北 🧭 \uFFFD")
        assertEquals(text, decodeSavedChat(text.encodeToByteArray()))
    }

    @Test fun malformedAnswersAreDamageWithoutChangingFilesOrHidingOtherChats() {
        val text = savedChat("North")
        val start = text.indexOf("North")
        val invalid = text.encodeToByteArray().apply { this[start] = 0xff.toByte() }
        val broken = text.encodeToByteArray().apply { this[start] = 0xe2.toByte(); this[start + 1] = 0x82.toByte() }
        val first = folder.newFile("invalid.json").apply { writeBytes(invalid) }
        val second = folder.newFile("broken.json").apply { writeBytes(broken) }
        val good = folder.newFile("good.json").apply { writeText(text) }
        val missing = File(folder.root, "missing.json")

        val read = shelfRead(listOf(first, missing, second, good)) { decodeSavedChat(it.readBytes()) }
        assertEquals(listOf(first, second), read.damaged)
        assertEquals(listOf(missing), read.unreadable)
        assertEquals(listOf(text), read.chats)
        assertArrayEquals(invalid, first.readBytes())
        assertArrayEquals(broken, second.readBytes())
        assertArrayEquals(text.encodeToByteArray(), good.readBytes())
    }

    @Test fun onlyFormatErrorsAreDamageAndOtherFailuresKeepTheFile() {
        val files = listOf("a", "b", "c", "d", "e").map { File("$it.json") }
        val read = shelfRead(files) { file ->
            when (file.name) {
                "b.json" -> throw IllegalArgumentException("bad")
                "c.json" -> throw IOException("disk")
                "e.json" -> throw OutOfMemoryError("memory")
                else -> file.name
            }
        }
        assertEquals(listOf("a.json", "d.json"), read.chats)
        assertEquals(listOf(File("b.json")), read.damaged)
        assertTrue(read.failed)
        assertEquals(listOf(File("c.json"), File("e.json")), read.unreadable)
    }

    @Test fun damageAloneIsNotAFailure() {
        val read = shelfRead<String>(listOf(File("x.json"))) { throw EOFException() }
        assertTrue(read.chats.isEmpty())
        assertEquals(listOf(File("x.json")), read.damaged)
        assertFalse(read.failed)
    }

    @Test fun cancellationIsNeverSwallowed() {
        try {
            shelfRead<String>(listOf(File("x.json"))) { throw kotlinx.coroutines.CancellationException("stopped") }
            fail("cancellation was swallowed")
        } catch (_: kotlinx.coroutines.CancellationException) { }
    }
}
