package com.bth0mp.fieldkit.mobile

import java.io.IOException
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GalleryTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun documentResultIsSingleUseAndNeverFallsBackToAnotherSelection() {
        val exports = GalleryExport<String>()
        val old = exports.begin("first")
        val selected = exports.begin("second")
        assertNull(exports.take(old))
        assertNull(exports.take(null))
        assertNull(GalleryExport<String>().take(selected))
        assertEquals("second", exports.take(selected))
        assertNull(exports.take(selected))
    }

    @Test fun concurrentWritersCannotBothClaimLastSlot() {
        val gallery = Gallery(temp.root)
        repeat(Gallery.LIMIT - 1) { gallery.keep { it.write(1) } }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val attempts = List(2) { n -> pool.submit<Boolean> {
                try { Gallery(temp.root).keep { it.write(n) }; true }
                catch (_: Gallery.Full) { false }
            } }
            assertEquals(1, attempts.count { it.get() })
            assertEquals(Gallery.LIMIT, gallery.entries().size)
        } finally { pool.shutdownNow() }
    }

    @Test fun legacyBackupIsRecoveredAndOversizeOrIncompleteFilesAreNotDecoded() {
        val gallery = Gallery(temp.root)
        temp.newFile("latest.png").writeText("interrupted")
        temp.newFile("latest.png.bak").writeText("previous")
        assertEquals("previous", gallery.readLatest()!!.decodeToString())
        val entry = gallery.keep { it.write(1) }
        val dir = temp.root.resolve("gallery")
        dir.resolve(".image-part").writeText("unfinished")
        dir.resolve("other.png").writeText("not an entry")
        assertEquals(listOf(entry), gallery.entries())
        dir.resolve(entry.id).writeBytes(ByteArray(Gallery.MAX_BYTES + 1))
        assertThrows(IOException::class.java) { gallery.read(entry) }
        gallery.remove(entry)
        assertTrue(gallery.entries().isEmpty())
    }

    @Test fun keepIsExplicitPersistentAndIndependentOfLatest() {
        val latest = temp.newFile("latest.png").apply { writeText("first") }
        val gallery = Gallery(temp.root)
        assertTrue(gallery.entries().isEmpty())
        val first = gallery.keep { it.write(latest.readBytes()) }
        latest.writeText("second")
        val second = gallery.keep { it.write(latest.readBytes()) }
        val reopened = Gallery(temp.root)
        assertEquals(setOf(first, second), reopened.entries().toSet())
        assertEquals("first", reopened.read(first).decodeToString())
        reopened.remove(first)
        assertThrows(IOException::class.java) { reopened.read(first) }
        assertThrows(IOException::class.java) { reopened.remove(first) }
        assertEquals(listOf(second), reopened.entries())
        assertEquals("second", latest.readText())
        assertThrows(IllegalArgumentException::class.java) { reopened.remove(first.copy(id = "../latest.png")) }
        assertEquals("second", latest.readText())
    }

    @Test fun fullGalleryRefusesWithoutEvictionAndRemovalFreesSpace() {
        val gallery = Gallery(temp.root)
        val kept = List(Gallery.LIMIT) { n -> gallery.keep { it.write(n) } }
        assertThrows(Gallery.Full::class.java) { gallery.keep { it.write(255) } }
        assertEquals(kept.toSet(), gallery.entries().toSet())
        gallery.remove(kept.first())
        val replacement = gallery.keep { it.write(0) }
        assertNotEquals(kept.first().id, replacement.id)
        assertThrows(IOException::class.java) { gallery.remove(kept.first()) }
        assertArrayEquals(byteArrayOf(0), gallery.read(replacement))
    }

    @Test fun failedWritesLeaveNoPartialEntriesOrDamagedLatest() {
        val gallery = Gallery(temp.root)
        val latest = temp.newFile("latest.png").apply { writeText("original") }
        assertThrows(IOException::class.java) { gallery.saveLatest { it.write(1); throw IOException() } }
        assertEquals("original", latest.readText())
        assertThrows(IOException::class.java) { gallery.keep { it.write(1); throw IOException() } }
        assertThrows(IOException::class.java) { gallery.keep { it.write(ByteArray(Gallery.MAX_BYTES + 1)) } }
        assertTrue(gallery.entries().isEmpty())
        gallery.saveLatest { it.write(2) }
        assertArrayEquals(byteArrayOf(2), latest.readBytes())
    }
}
