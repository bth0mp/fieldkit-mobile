package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class ShelfTest {
    @Test fun matchesAcrossFilesWithoutRetainingGuideBodies() {
        val docs = listOf(ShelfSource("one.md", text = { "x".repeat(948) + "BLUEBIRD" }),
            ShelfSource("broken.txt", text = { throw SecurityException() }),
            ShelfSource("two.txt", text = { "Bluebird trail" }))
        val result = searchShelf(docs, "  bluebird  ")
        assertEquals(listOf("one.md", "two.txt"), result.hits.map { it.book })
        assertTrue(result.hits.first().read().body.contains("BLUEBIRD"))
        assertEquals(listOf("broken.txt"), result.unavailable)
        assertTrue(searchShelf(docs, "").hits.isEmpty())
        assertThrows(CancellationException::class.java) { searchShelf(docs, "test") { throw CancellationException() } }
    }
    // "Check access or rebuild the index" does not help with a file in a format the reader cannot use.
    // The search names the reason instead, as the Library list does under the file.
    @Test fun anArchiveInAFormatThatCannotBeReadIsNamedWithItsReason() {
        val reason = "This archive uses XZ compression, which Fieldkit cannot read. Get a current edition."
        val docs = listOf(ShelfSource("old.zim", archive = { throw ArchiveRefusal(reason) }),
            ShelfSource("trail.txt", text = { "Bluebird trail" }),
            ShelfSource("locked.zim", archive = { throw SecurityException() }))
        val result = searchShelf(docs, "bluebird")
        assertEquals(listOf("trail.txt"), result.hits.map { it.book })
        assertEquals(listOf("1. old.zim · $reason"), result.gaps)
        assertEquals(listOf("locked.zim"), result.unavailable)
        assertTrue(result.limited)
    }

    @Test fun findsTitlesInTwoArchivesAndRechecksAccess() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val file = File(sample!!)
        var allowed = true
        val docs = listOf(ShelfSource("copied.zim", archive = { Archive(file) }),
            ShelfSource("linked.zim", archive = { Archive { if (!allowed) throw SecurityException(); file.inputStream() } }))
        val result = searchShelf(docs, "Abacus")
        val hits = result.hits.filter { it.label == "Abacus" }
        assertEquals(2, hits.size)
        assertEquals("Abacus · copied.zim", hits.first().read().title)
        assertTrue(hits.last().read().body.contains("abacus", true))
        allowed = false
        assertThrows(SecurityException::class.java) { hits.last().read() }
        assertEquals(listOf("linked.zim"), searchShelf(docs, "Abacus").unavailable)
    }
    @Test fun searchReachesPastBrowseWindowAndFlagsTruncation() {
        val file = File.createTempFile("late-title", ".zim")
        try {
            val n = 30001
            val b = java.nio.ByteBuffer.allocate(128 + n * 8 + 80).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.putInt(0, 72173914).putShort(4, 6).putInt(24, n).putInt(28, 1)
            b.putLong(32, 128).putLong(48, 80).putLong(56, 88)
            b.position(88); b.put("text/plain".toByteArray())
            val first = 128 + n * 8
            repeat(n) { b.putLong(128 + it * 8, first.toLong() + if (it == n - 1) 40 else 0) }
            for ((pos, title) in listOf(first to "Earlier", first + 40 to "Last title")) {
                b.put(pos + 3, 'C'.code.toByte()); b.position(pos + 16); b.put(title.toByteArray())
            }
            file.writeBytes(b.array())
            val source = listOf(ShelfSource("late.zim", archive = { Archive(file) }))
            assertEquals("Last title", searchShelf(source, "last").hits.single().label)
            assertTrue(searchShelf(source, "earlier").limited)
            var checks = 0
            assertThrows(CancellationException::class.java) {
                searchShelf(source, "missing") { if (++checks == 4) throw CancellationException() }
            }
        } finally { file.delete() }
    }
}
