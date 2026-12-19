package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

class TitlePageTest {
    private fun directory(count: Int = 30161, test: (File) -> Unit) {
        val file = File.createTempFile("directory", ".zim")
        try {
            val buffer = ByteBuffer.allocate(128 + count * 48 + 16).order(LITTLE_ENDIAN)
            buffer.putInt(0, 72173914).putShort(4, 6).putInt(24, count).putInt(28, 1)
            buffer.putLong(32, 128).putLong(48, 80).putLong(56, 88).putLong(72, buffer.capacity() - 16L)
            buffer.position(88)
            buffer.put("text/plain\u0000\u0000".toByteArray())
            repeat(count) { i ->
                val offset = 128 + count * 8 + i * 40
                buffer.putLong(128 + i * 8, offset.toLong())
                buffer.put(offset + 3, 'C'.code.toByte()).putInt(offset + 12, i)
                buffer.position(offset + 16)
                val name = when {
                    i < 30000 -> "Early"
                    i < 50000 -> "Late"
                    else -> "Final"
                }
                buffer.put("$i\u0000$name\u0000".toByteArray())
            }
            file.writeBytes(buffer.array())
            test(file)
        } finally { file.delete() }
    }

    @Test fun matchingNamesKeepExactLocationsAndStopAtEnd() = directory { file ->
        val archive = Archive(file)
        val one = archive.titlePage(" late ") {}
        val two = archive.titlePage("Late", one.through, one.edition) {}
        val last = archive.titlePage("Late", two.through, two.edition) {}
        assertEquals(listOf(80, 80, 1), listOf(one, two, last).map { it.hits.size })
        assertEquals((30000..30160).toList(), (one.hits + two.hits + last.hits).map { it.blob })
        assertTrue(one.more && two.more && !last.more)
        assertEquals(last.total, last.through)
        assertThrows(IllegalArgumentException::class.java) { archive.titlePage("a", -1) {} }
        assertThrows(IllegalArgumentException::class.java) { archive.titlePage("a".repeat(951)) {} }
    }

    @Test fun cancellationRevocationAndChangedEditionDoNotAdvanceTheCursor() = directory { file ->
        var revoked = false
        val archive = Archive { if (revoked) throw SecurityException() else file.inputStream() }
        val page = archive.titlePage("") {}
        var calls = 0
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            archive.titlePage("Late", page.through, page.edition) {
                if (++calls == 4) throw java.util.concurrent.CancellationException()
            }
        }
        revoked = true
        assertThrows(SecurityException::class.java) { archive.titlePage("", page.through, page.edition) {} }
        revoked = false
        assertEquals(80, archive.titlePage("", page.through, page.edition) {}.hits.first().blob)
        java.io.RandomAccessFile(file, "rw").use { it.seek(file.length() - 1); it.write(1) }
        assertThrows(IllegalArgumentException::class.java) { archive.titlePage("", page.through, page.edition) {} }
    }

    @Test fun emptyRangeContinuesAndNavigationIsBounded() = directory(50161) { file ->
        val archive = Archive(file)
        val start = archive.titlePage("Final") {}
        assertEquals(50000, start.hits.first().blob)
        assertTrue(start.more)
        val empty = archive.titlePage("absent", clock = slowClock()) {}
        assertTrue(empty.hits.isEmpty() && empty.more)
        assertEquals(64, empty.through)
        val cursor = TitlePosition().next(empty)
        assertEquals(0, cursor.previous().first)
        val tail = archive.titlePage("absent", cursor.first, cursor.edition) {}
        assertTrue(tail.hits.isEmpty() && !tail.more)
        assertEquals(50161, tail.through)
        assertThrows(IllegalArgumentException::class.java) { cursor.next(tail) }
        var current = TitlePosition()
        repeat(102) { current = current.next(archive.titlePage("", current.first, current.edition) {}) }
        assertEquals(100, current.history.size)
        assertEquals(8080, current.previous().first)
    }

    @Test fun realArchivePagesAgreeWithDirectoryAndReopen() {
        val sample = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeTrue(sample != null)
        val archive = Archive(File(sample!!))
        val first = archive.titlePage("") {}
        val second = archive.titlePage("", first.through, first.edition) {}
        assertEquals(archive.scanTitles("", 160, {}), first.hits + second.hits)
        assertTrue(archive.read(second.hits.first()).isNotBlank())
    }

    @Test fun firstHitsCanStartAfterThirtyThousandEntries() = directory { file ->
        val hits = Archive(file).lookup(" late ")
        assertEquals((30000 until 30080).toList(), hits.map { it.blob })
    }

    // A clock that moves one second per call: a page then ends after its first 64 entries.
    private fun slowClock(): () -> Long {
        var ticks = 0L
        return { ticks++ * 1_000_000_000L }
    }

    @Test fun timeLimitEndsPagesEarlyAndTheyStillCoverTheListOnce() = directory(1_000) { file ->
        val archive = Archive(file)
        val clock = slowClock()
        var page = archive.titlePage("Early", clock = clock) {}
        val seen = page.hits.toMutableList()
        assertEquals(64, page.through)
        while (page.more) {
            page = archive.titlePage("Early", page.through, page.edition, clock = clock) {}
            seen += page.hits
        }
        assertEquals(archive.scanTitles("Early", 1_000, {}), seen)
        assertEquals(page.total, page.through)
    }
}
