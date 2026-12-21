package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class PdfEvidenceTest {
    private val book = PdfBook(File("private/unique.pdf"), "Trail")
    private val text = "a".repeat(949) + "🔥" + "road ".repeat(400) + "bridge 12"
    private val page = PdfResult(7, text = text, renderHash = fingerprint("layout"), pageWidth = 612, pageHeight = 792)
    private fun saved(p: Passage) = Turn("where", "answer", "model", p.title, p.body,
        links = decodeLinks(p.links.encodeLinks()))

    @Test fun reviewedSearchHitReopensItsOwnPageAndExactRangeAfterReload() = runBlocking {
        val p = pdfPassages(book, 4, page, "BRIDGE").single()
        assertTrue(p.title.contains("page 4"))
        assertTrue(p.body.endsWith("bridge 12"))
        assertTrue(p.body.length <= 950)
        val turn = saved(p)
        assertEquals(p, ThreadLog(turns = listOf(turn)).revisit(0).source)
        assertFalse(turn.links.encodeLinks().contains("unique"))
        assertFalse(sourcePrompt(p, "where").contains(page.renderHash))
        val citation = turn.citations().single()
        val result = citation.openPdf(listOf(book.copy(file = File("other")), book)) { target, number ->
            assertEquals(book, target)
            assertEquals(4, number)
            page
        }
        val found = result.original as Original.Found
        assertEquals(p.body, found.body.substring(found.highlight))
        assertSame(page, result.page)
    }

    @Test fun blankOversizeOrInvalidPageCannotAttachAndCutsRespectEmoji() {
        val parts = pdfPassages(book, 1, page, "")
        assertEquals(text, parts.joinToString("") { it.body })
        assertTrue(parts.all { it.body.length <= 950 && !it.body.first().isLowSurrogate() })
        assertTrue(pdfPassages(book, 0, page, "").isEmpty())
        assertTrue(pdfPassages(book, 8, page, "").isEmpty())
        assertTrue(pdfPassages(book, 1, page, "absent").isEmpty())
        for (bad in listOf("  ", "x".repeat(PDF_TEXT + 1))) {
            assertTrue(pdfPassages(book, 1, page.copy(text = bad), "").isEmpty())
        }
        val encoded = parts.first().links.encodeLinks()
        for (bad in listOf("0", "-1", "2147483648", "1:1")) {
            assertTrue(decodeLinks(encoded.substringBeforeLast(':') + ":$bad").isEmpty())
        }
    }

    @Test fun changedMissingOrFailedRenderDoesNotSubstituteOrEraseEvidence() = runBlocking {
        val turn = saved(pdfPassages(book, 4, page, "bridge").single())
        val citation = turn.citations().single()
        for (changed in listOf(page.copy(text = "b" + text.drop(1)), page.copy(pageWidth = 600))) {
            val result = citation.openPdf(listOf(book)) { _, _ -> changed }
            assertEquals(Original.Changed, result.original)
            assertNull(result.page)
        }
        assertEquals(Original.Unavailable, citation.openPdf(listOf(book.copy(file = File("other")))) { _, _ -> fail(); page }.original)
        assertEquals(Original.Unavailable, citation.openPdf(listOf(book)) { _, _ -> throw IOException() }.original)
        assertEquals(Original.Unavailable, citation.openPdf(listOf(book)) { _, _ -> throw OutOfMemoryError() }.original)
        assertEquals(Original.Changed, turn.copy(excerpt = "?" + turn.excerpt.drop(1)).citations().single()
            .openPdf(listOf(book)) { _, _ -> page }.original)
        val timedOut = citation.openPdf(listOf(book)) { _, _ -> withTimeout(0L) { page } }
        assertEquals(Original.Unavailable, timedOut.original)
        assertTrue(citation.saved.endsWith("bridge 12"))
    }

    @Test fun newCitationSurvivesARendererChangeButNotAChangedPageOrText() = runBlocking {
        val citation = saved(pdfPassages(book, 4, page, "bridge").single()).citations().single()
        val rerendered = page.copy(renderHash = fingerprint("renderer update"))
        assertTrue(citation.openPdf(listOf(book)) { _, _ -> rerendered }.original is Original.Found)
        assertEquals(Original.Changed, citation.openPdf(listOf(book)) { _, _ -> page.copy(text = "b" + text.drop(1)) }.original)
    }

    @Test fun citationSavedByEarlierBuildStillUsesItsRenderedPixelStamp() = runBlocking {
        val passage = pdfPassages(book, 4, page, "bridge").single()
        val oldStamp = fingerprint("4:${page.count}:${page.renderHash}:${page.text}")
        val citation = Citation(passage.links.single().copy(digest = oldStamp), passage.body)
        val found = citation.openPdf(listOf(book)) { _, _ -> page }.original as Original.Found
        assertEquals(passage.body, found.body.substring(found.highlight))
        assertEquals(Original.Changed, citation.openPdf(listOf(book)) { _, _ -> page.copy(renderHash = fingerprint("renderer update")) }.original)
        assertEquals(Original.Changed, citation.openPdf(listOf(book)) { _, _ -> page.copy(text = "b" + text.drop(1)) }.original)
    }

    @Test fun cancelWhileReopeningPropagates() {
        val citation = saved(pdfPassages(book, 4, page, "bridge").single()).citations().single()
        assertThrows(CancellationException::class.java) {
            runBlocking { citation.openPdf(listOf(book)) { _, _ -> throw CancellationException("back") } }
        }
    }
}
