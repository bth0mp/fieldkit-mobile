package com.bth0mp.fieldkit.mobile

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageStyleTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun stalePreviewAndLowMemoryCannotStart() {
        val expected = ImageStyle.Ink.preview("lake")!!
        assertNull(ImageRender.start(ImageStyle.Ink, "hill", expected, Fit("OK")))
        assertNull(ImageRender.start(ImageStyle.Plain, "lake", expected, Fit("OK")))
        assertNull(ImageRender.start(ImageStyle.Ink, "lake", expected, Fit("Low memory", false)))
    }

    @Test fun discardAndSaveFailurePreserveLatestAndKeptAcrossRestart() = runBlocking {
        val gallery = Gallery(temp.root)
        gallery.saveLatest { it.write(1) }
        val kept = gallery.keep { it.write(2) }
        val preview = ImageStyle.Wash.preview("lake")!!
        fun start() = ImageRender.start(ImageStyle.Wash, "lake", preview, Fit("OK"))!!
        val canceled = start()
        assertNull(canceled.run({ canceled.discard(); 3 }, { fail("discarded result reached save") }))
        try {
            start().run({ 4 }, { pixel -> gallery.saveLatest { it.write(pixel); throw IOException() } })
            fail("save failure swallowed")
        } catch (_: IOException) { }
        val reopened = Gallery(temp.root)
        assertArrayEquals(byteArrayOf(1), reopened.readLatest())
        assertArrayEquals(byteArrayOf(2), reopened.read(kept))
        val render = start()
        val result = render.run({ assertEquals(preview, it); 5 }, { pixel ->
            render.discard()
            assertEquals(RenderPhase.Saving, render.phase)
            gallery.saveLatest { it.write(pixel) }
        })
        assertEquals(5, result)
        assertArrayEquals(byteArrayOf(5), reopened.readLatest())
        assertArrayEquals(byteArrayOf(2), reopened.read(kept))
    }
    @Test fun previewPreservesSubjectAndSwitchingNeverStacksStyles() {
        val draft = "  🏕 lake\nat dusk  "
        val subject = draft.trim()
        val prompts = ImageStyle.entries.map { it.preview(draft)!! }
        assertEquals(subject, ImageStyle.Plain.preview(draft))
        assertEquals(ImageStyle.entries.size, prompts.distinct().size)
        assertTrue(prompts.all { it.endsWith(subject) })
        assertEquals("  🏕 lake\nat dusk  ", draft)
    }

    @Test fun refusesOverflowRatherThanClippingSubjectOrSplittingEmoji() {
        for (style in ImageStyle.entries) {
            val exact = "a".repeat(style.room - 2) + "😀"
            assertEquals(360, style.preview(exact)!!.length)
            assertNull(style.preview("a$exact"))
            assertNull(style.preview("\n "))
            assertNull(style.preview("bad\uD800"))
            assertNull(style.preview("a\u0000b"))
        }
    }
}
