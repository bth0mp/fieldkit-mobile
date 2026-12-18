package com.bth0mp.fieldkit.mobile

import java.io.IOException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GalleryEffectTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun previewPreservesAlphaAndSourceAndRejectsUnexpectedSize() {
        val pixels = IntArray(384 * 384) { 0x40ff0000 }
        val mono = GalleryEffect.Silver.applyTo(pixels)
        assertEquals(0x404d4d4d, mono.first())
        assertTrue(pixels.all { it == 0x40ff0000 })
        assertEquals(GalleryEffect.entries.size, GalleryEffect.entries.map { it.applyTo(pixels).last() }.distinct().size)
        assertThrows(IllegalArgumentException::class.java) { GalleryEffect.Silver.applyTo(IntArray(1)) }
    }

    @Test fun abandonedPreviewWritesNothingAndExplicitCopySurvivesRestart() {
        val gallery = Gallery(temp.root)
        gallery.saveLatest { it.write(5) }
        val original = gallery.keep { it.write(1) }
        val source = GallerySource(original, gallery.read(original))
        GalleryEffect.Silver.applyTo(IntArray(384 * 384))
        assertEquals(listOf(original), Gallery(temp.root).entries())
        val copy = gallery.keepEdit(source) { it.write(2) }
        val reopened = Gallery(temp.root)
        assertEquals(setOf(original, copy), reopened.entries().toSet())
        assertArrayEquals(byteArrayOf(1), reopened.read(original))
        assertArrayEquals(byteArrayOf(2), reopened.read(copy))
        assertArrayEquals(byteArrayOf(5), reopened.readLatest())
    }

    @Test fun changedOrRemovedOriginalBlocksSaveBeforeEncoding() {
        val gallery = Gallery(temp.root)
        val original = gallery.keep { it.write(1) }
        val source = GallerySource(original, gallery.read(original))
        temp.root.resolve("gallery").resolve(original.id).writeBytes(byteArrayOf(2))
        assertThrows(IOException::class.java) { gallery.keepEdit(source) { fail() } }
        assertArrayEquals(byteArrayOf(2), gallery.read(original))
        gallery.remove(original)
        assertThrows(IOException::class.java) { gallery.keepEdit(source) { fail() } }
        assertTrue(gallery.entries().isEmpty())
    }

    @Test fun failedEncodingAndFullGalleryNeverEvict() {
        val gallery = Gallery(temp.root)
        val original = gallery.keep { it.write(1) }
        val source = GallerySource(original, gallery.read(original))
        assertThrows(IOException::class.java) { gallery.keepEdit(source) { it.write(2); throw IOException() } }
        assertEquals(listOf(original), gallery.entries())
        repeat(Gallery.LIMIT - 1) { gallery.keep { it.write(3) } }
        val before = gallery.entries()
        assertThrows(Gallery.Full::class.java) { gallery.keepEdit(source) { fail() } }
        assertEquals(before, Gallery(temp.root).entries())
        assertArrayEquals(byteArrayOf(1), gallery.read(original))
    }
}
