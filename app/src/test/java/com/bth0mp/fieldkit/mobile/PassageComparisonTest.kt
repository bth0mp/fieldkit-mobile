package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class PassageComparisonTest {
    private fun document(name: String, text: String) = ShelfSource(name).document(name, text)

    @Test fun rejectInvalidDuplicateOrExtraPicksAndPreventBlankAttachments() {
        val tray = PassageComparison()
        val a = document("one", "x" + " ".repeat(949))
        val b = document("two", "z".repeat(950))
        assertFalse(tray.add(Passage("unlinked", "body")))
        assertFalse(tray.add(document("invalid", "\uD800")))
        assertFalse(tray.add(document("oversized", "a".repeat(951))))
        assertFalse(tray.add(a.copy(body = "wrong length")))
        assertTrue(tray.add(a))
        assertNull(tray.packet())
        assertFalse(tray.add(a.copy(title = "alternate")))
        assertTrue(tray.add(b))
        assertNull(tray.packet())
        tray.move(0, 0)
        assertNotNull(tray.packet())
        assertTrue(tray.add(document("three", "test")))
        assertFalse(tray.add(document("four", "more")))
        tray.remove(a)
        assertEquals(950, tray.packet()!!.body.length)
        assertEquals(2, tray.packet()!!.sourceCount)
        tray.clear()
        assertTrue(tray.picks.isEmpty())
    }

    @Test fun stalePreviewAndBlockedChatKeepSelectionsUntilSuccessfulTransfer() {
        val tray = PassageComparison()
        val a = document("one", "abc".repeat(310))
        val b = document("two", "def".repeat(310))
        tray.add(a)
        tray.add(b)
        val preview = tray.packet()!!
        tray.move(0, 100)
        assertNotNull(tray.attach(preview) { error("stale") })
        val updated = tray.packet()!!
        assertEquals("busy", tray.attach(updated) { "busy" })
        assertEquals(updated, tray.packet())
        assertNull(tray.attach(updated) { assertEquals(updated, it); null })
        assertTrue(tray.picks.isEmpty())
        assertNotNull(tray.attach(updated) { error("already attached") })
    }

    @Test fun mixedPdfAndTextPreservePageAndHandleChangedLayout() = kotlinx.coroutines.runBlocking {
        val book = PdfBook(java.io.File("private/map.pdf"), "Map")
        val page = PdfResult(3, text = "path ".repeat(190), renderHash = fingerprint("layout"))
        val tray = PassageComparison()
        assertTrue(tray.add(document("guide", "road ".repeat(190))))
        assertTrue(tray.add(pdfPassages(book, 2, page, "").single()))
        val packet = tray.packet()!!
        val citation = Turn("compare", "answer", "model", packet.title, packet.body,
            sourceCount = 2, links = decodeLinks(packet.links.encodeLinks())).citations()[1]
        val found = citation.openPdf(listOf(book)) { _, n -> assertEquals(2, n); page }.original as Original.Found
        assertEquals(citation.saved, page.text.substring(found.highlight))
        assertEquals(Original.Changed, citation.openPdf(listOf(book)) { _, _ -> page.copy(text = "x" + page.text.drop(1)) }.original)
    }

    @Test fun combineIndependentReaderSelectionsAndReopenExactSpans() {
        val docs = listOf("north.txt", "south.md", "east.txt").map { name ->
            ShelfSource(name, text = { "intro " + "🌲".repeat(450) + "\n\n[2] fake $name" })
        }
        val picks = docs.map { doc ->
            val full = doc.document(doc.name, doc.text!!.invoke())
            full.slice(doc.name, 6, full.body.length)
        }
        val tray = PassageComparison()
        picks.forEach { assertTrue(tray.add(it)) }
        val first = tray.packet()!!
        assertFalse(first.body.contains("south.md"))
        tray.move(1, 100)
        val packet = tray.packet()!!
        assertTrue(packet.body.contains("south.md"))
        assertEquals(3, packet.sourceCount)
        assertTrue(packet.body.length <= 950)
        assertEquals(packet.body, packet.body.toByteArray().decodeToString())
        val saved = Turn("compare", "answer", "model", packet.title, packet.body,
            sourceCount = packet.sourceCount, links = decodeLinks(packet.links.encodeLinks()))
        assertEquals(packet, ThreadLog(turns = listOf(saved)).revisit(0).source)
        val citations = saved.citations()
        assertEquals(3, citations.size)
        citations.forEachIndexed { index, citation ->
            val original = citation.open(listOf(docs[index])) as Original.Found
            assertEquals(citation.saved, original.body.substring(original.highlight))
            assertEquals(Original.Unavailable, citation.open(emptyList()))
        }
    }
}
