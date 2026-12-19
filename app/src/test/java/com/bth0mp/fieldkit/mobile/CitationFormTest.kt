package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Article text is now split at block boundaries. A passage or field kit reference saved before that carries
// the digest of the earlier text, and must still open.
class CitationFormTest {
    private fun sample(): File {
        val path = System.getenv("ZIM_SAMPLE")
        assumeTrue(path != null)
        return File(path!!)
    }

    @Test fun aCitationSavedFromTheEarlierTextStillOpens() {
        val file = sample()
        val archive = Archive(file)
        val source = ShelfSource("WikiCiv.zim", archive = { Archive(file) })
        val changed = mutableListOf<Archive.Article>()
        archive.scanTitles("", Int.MAX_VALUE, {}) { item, _ ->
            if (item.html && archive.readEarlier(item) != archive.read(item)) changed.add(item)
        }
        assertTrue("the fixture has articles whose text changed", changed.isNotEmpty())
        val stamp = archive.stamp()
        for (item in changed.take(5)) {
            val now = archive.read(item)
            val earlier = archive.readEarlier(item)
            assertEquals(now, archive.readCitation(item, stamp, {}))
            assertEquals(now, archive.readCitation(item, stamp, {}, fingerprint(now)))
            assertEquals(earlier, archive.readCitation(item, stamp, {}, fingerprint(earlier)))
            assertEquals("an unknown digest gets the current text, which then reads as changed",
                now, archive.readCitation(item, stamp, {}, "0"))
            assertNull(archive.readCitation(item, "0", {}, fingerprint(earlier)))

            for (text in listOf(earlier, now)) {
                val saved = source.document(item.name, text, archive, item).slice(item.name, 0, minOf(200, text.length))
                val opened = Citation(saved.links.single(), saved.body).open(listOf(source))
                assertEquals(Original.Found(text, 0 until saved.body.length), opened)
            }
            // The digest of one form with the words of the other is still a change.
            val mixed = source.document(item.name, earlier, archive, item).links.single().copy(length = 1)
            assertEquals(Original.Changed, Citation(mixed, "\u0001").open(listOf(source)))
        }
    }
}
