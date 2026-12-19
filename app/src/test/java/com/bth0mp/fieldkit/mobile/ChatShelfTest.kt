package com.bth0mp.fieldkit.mobile

import java.io.EOFException
import java.io.File
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class ChatShelfTest {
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
