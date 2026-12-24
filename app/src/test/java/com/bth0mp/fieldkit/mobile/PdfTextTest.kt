package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

// Ask library reads the saved text of a PDF page by page. A passage from it has to reopen the page it came from.
class PdfTextTest {
    private val dir = Files.createTempDirectory("pdf-text").toFile()
    private val shelf = PdfShelf(dir)
    private val store = PdfTextStore(dir)
    private val pages = listOf(
        PdfPageText(612, 792, "Contents"),
        PdfPageText(612, 792, ""),
        PdfPageText(612, 792, "A pond spillway carries flood water around the dam. Line the spillway with sod."))
    private fun book(title: String = "Ponds") = shelf.save(title, "%PDF-1.7 test".byteInputStream()) {}

    @After fun clean() { dir.deleteRecursively() }

    @Test fun savedTextIsListedReadBackAndCounted() {
        val book = book()
        assertNull(store.state(book))
        store.save(book, pages)
        assertEquals(PdfTextState(3, 2), store.state(book))
        val read = mutableListOf<Passage>()
        store.read(book) { read += it }
        assertEquals(listOf(1, 3), read.map { it.links.single().pdfPage })
        assertEquals(pages[2].text, read[1].body)
        assertEquals("the text file is not another book", listOf(book), shelf.books())
    }

    @Test fun askLibraryFindsThePageAndTheCitationReopensIt() = runBlocking {
        val book = book()
        store.save(book, pages)
        val question = "How do I line a pond spillway?"
        val passage = retrieve(question, listOf(store.source(book))).matches.single()
        assertTrue(passage.title, passage.title.contains("page 3"))
        val turn = Turn(question, "answer", "model", passage.title, passage.body, links = decodeLinks(passage.links.encodeLinks()))
        val shown = PdfResult(3, text = pages[2].text, renderHash = "x", pageWidth = 612, pageHeight = 792)
        val original = turn.citations().single().openPdf(shelf.books()) { target, number ->
            assertEquals(book, target); assertEquals(3, number); shown
        }.original as Original.Found
        assertEquals(passage.body, original.body.substring(original.highlight))
    }

    @Test fun aContentsPageIsNotOfferedAsEvidence() {
        val book = book()
        val dots = (1..6).joinToString("\n") { "Pond spillway size, part $it ............ $it" }
        val figures = (1..9).joinToString("\n") { "Figure $it Pond spillway size and shape\n${it + 20}" }
        val table = "Table 3 Pond spillway size\n" + (1..20).joinToString("\n") { "Pond of $it acres 1.5 $it" }
        store.save(book, listOf(dots, figures, table).map { PdfPageText(612, 792, it) })
        val found = retrieve("What size should a pond spillway be?", listOf(store.source(book)))
        assertEquals("only the page with the figures themselves", listOf(3), found.matches.map { it.links.single().pdfPage })
        assertEquals(setOf(1, 2), found.suggestions.map { it.links.single().pdfPage }.toSet())
    }

    @Test fun librarySearchListsMatchingPages() {
        val book = book()
        store.save(book, pages)
        val hit = searchShelf(listOf(store.source(book)), "flood water").hits.single()
        assertEquals("Page 3", hit.label)
        assertTrue(hit.preview!!.contains("flood water"))
        assertEquals(3, hit.read().links.single().pdfPage)
        assertTrue(searchShelf(listOf(store.source(book)), "volcano").hits.isEmpty())
    }

    @Test fun aLongPdfDoesNotCrowdOutTheRestAndSaysSo() {
        val long = book("Long")
        store.save(long, List(40) { PdfPageText(612, 792, "Boil water on page $it.") })
        val note = ShelfSource("note.txt", text = { "Boil water first." })
        val result = searchShelf(listOf(store.source(long), note), "boil water")
        assertEquals(listOf(long.label, "note.txt"), result.hits.map { it.book }.distinct())
        assertEquals(12, result.hits.count { it.book == long.label })
        assertTrue(result.gaps.single().contains("more pages match"))
    }

    @Test fun contentsPagesAreListedAfterThePagesTheyPointTo() {
        val book = book()
        val contents = (1..6).joinToString("\n") { "Spillway part $it ............ $it" }
        store.save(book, (listOf(contents) + List(12) { "The spillway on page ${it + 2}." }).map { PdfPageText(612, 792, it) })
        val found = searchShelf(listOf(store.source(book)), "spillway")
        assertEquals((2..13).map { "Page $it" }, found.hits.map { it.label })
        assertTrue(found.gaps.single(), "1 more page matches" in found.gaps.single())
        store.save(book, listOf(contents, "The spillway.").map { PdfPageText(612, 792, it) })
        assertEquals(listOf("Page 2", "Page 1"), searchShelf(listOf(store.source(book)), "spillway").hits.map { it.label })
    }

    @Test fun textThatIsDamagedOrFromAnotherFileIsNotUsed() {
        val book = book()
        store.save(book, pages)
        val file = dir.listFiles()!!.single { it.extension == "text" }
        val whole = file.readBytes()
        file.writeBytes(whole.copyOf(6))
        assertNull(store.state(book))
        file.writeBytes(whole.copyOf(whole.size - 5))
        val cut = retrieve("pond spillway", listOf(store.source(book)))
        assertEquals("a cut file is reported, not silently skipped", 1, cut.unavailable)
        file.writeBytes(whole)
        book.file.appendText("changed")
        assertNull(store.state(book))
    }

    private fun refused(book: PdfBook) {
        val result = retrieve("Contents", listOf(store.source(book)))
        assertEquals(1, result.unavailable)
        assertTrue(result.matches.isEmpty() && result.suggestions.isEmpty())
        assertNull(PdfTextStore(dir).state(book))
    }

    @Test fun extraBytesAreNotAnotherPage() {
        val book = book()
        store.save(book, pages)
        book.textFile.appendBytes(byteArrayOf(0))
        refused(book)
    }

    @Test fun headerCountsMustAgreeWithTheRecords() {
        val book = book()
        store.save(book, pages)
        val whole = book.textFile.readBytes()
        for ((offset, count) in listOf(12 to Int.MAX_VALUE, 16 to 1, 20 to 4)) {
            book.textFile.writeBytes(java.nio.ByteBuffer.wrap(whole.clone()).putInt(offset, count).array())
            refused(book)
        }
    }

    @Test fun invalidLastRecordCannotExposeEarlierText() {
        val book = book()
        for (bad in listOf(pages.last().copy(width = 0), pages.last().copy(height = -1),
            pages.last().copy(text = "x".repeat(PDF_TEXT + 1)))) {
            store.save(book, pages + bad)
            refused(book)
        }
    }

    @Test fun totalTextLimitAppliesAcrossRecords() {
        val book = book()
        val full = PdfPageText(612, 792, "x".repeat(PDF_TEXT))
        val tail = full.copy(text = "x".repeat(PDF_TEXT_TOTAL % PDF_TEXT))
        val limit = List(PDF_TEXT_TOTAL / PDF_TEXT) { full } + tail
        store.save(book, limit)
        assertEquals(PdfTextState(limit.size, limit.size), store.state(book))
        store.save(book, limit + pages.first())
        refused(book)
    }

    @Test fun aReadUsesOneCompleteSnapshotAndTheNextReadChecksAgain() {
        val book = book()
        val long = pages.last().copy(text = "x".repeat(PDF_TEXT))
        store.save(book, pages + long)
        val numbers = mutableListOf<Int?>()
        store.read(book) {
            numbers += it.links.single().pdfPage
            if (numbers.size == 1) book.textFile.writeBytes(byteArrayOf())
        }
        assertEquals(listOf(1, 3, 4), numbers)
        refused(book)
    }

    @Test fun cancellationIsNotAnUnavailableBook() {
        val book = book()
        store.save(book, pages)
        val stop = java.util.concurrent.CancellationException()
        var checked = 0
        assertSame(stop, assertThrows(java.util.concurrent.CancellationException::class.java) {
            retrieve("Contents", listOf(store.source(book))) { if (++checked == 2) throw stop }
        })
        assertSame(stop, assertThrows(java.util.concurrent.CancellationException::class.java) {
            store.read(book) { throw stop }
        })
        assertEquals(PdfTextState(3, 2), store.state(book))
    }

    @Test fun textLeftByAnInterruptedSaveIsCleared() {
        val book = book()
        File(dir, ".text-incoming").writeText("half a page")
        shelf.books()
        assertFalse(File(dir, ".text-incoming").exists())
        assertTrue(book.file.exists())
    }

    @Test fun aNewCopyDoesNotWaitForTextBeingSaved() {
        val held = java.util.concurrent.CountDownLatch(1)
        val done = java.util.concurrent.CountDownLatch(1)
        val writer = Thread { changingPdfText { held.countDown(); done.await() } }.apply { start() }
        held.await()
        try { assertEquals(listOf(book()), shelf.books()) } finally { done.countDown(); writer.join() }
    }

    @Test fun aSearchOfAPdfWithUnreadPagesSaysItIsPartial() {
        val book = book()
        store.save(book, pages + PdfPageText(612, 792, "", unread = true))
        val source = store.source(book, store.state(book)!!.unread)
        val found = retrieve("How do I line a pond spillway?", listOf(source))
        assertTrue(found.limited)
        assertTrue(found.select("q", "q", setOf(0))!!.partialSearch)
        assertTrue(searchShelf(listOf(source), "spillway").gaps.single(), "1 page could not be read in full" in searchShelf(listOf(source), "spillway").gaps.single())
        assertFalse(retrieve("How do I line a pond spillway?", listOf(store.source(book))).limited)
    }

    @Test fun aLongContentsPageIsKnownEvenWhenTheExcerptLooksPlain() {
        val book = book()
        val page = (1..6).joinToString("\n") { "Chapter $it ............ $it" } + "\n" + "Other text. ".repeat(200) + "The pond spillway is here."
        store.save(book, listOf(PdfPageText(612, 792, page)))
        val question = "What color is a pond spillway?"
        val closest = retrieve(question, listOf(store.source(book))).suggestions.single()
        assertFalse("...." in closest.body)
        assertNull(shorterQuestion(question, closest))
    }

    @Test fun noShorterSearchIsOfferedForAContentsPage() {
        val book = book()
        store.save(book, listOf(PdfPageText(612, 792, (1..6).joinToString("\n") { "Pond spillway $it ............ $it" })))
        val question = "What color is a pond spillway?"
        val closest = retrieve(question, listOf(store.source(book))).suggestions.single()
        assertNull(shorterQuestion(question, closest))
    }

    @Test fun textIsNeverPublishedWhileACopyIsBeingRemoved() {
        repeat(200) {
            val book = book()
            val saving = Thread { store.save(book, pages) }.apply { start() }
            shelf.remove(book)
            saving.join()
            assertEquals(emptyList<String>(), dir.listFiles()!!.map { it.name })
        }
    }

    @Test fun removingACopyRemovesItsText() {
        val book = book()
        val other = book("Other")
        store.save(book, pages)
        store.save(other, pages)
        shelf.remove(book)
        assertEquals(listOf(other), shelf.books())
        assertEquals(1, dir.listFiles()!!.count { it.extension == "text" })
        // Text left by a copy that went another way is cleared the next time the shelf is read.
        assertTrue(other.file.delete())
        shelf.books()
        assertEquals(0, dir.listFiles()!!.count { it.extension == "text" })
        store.save(other, pages)
        assertEquals("no text is kept for a copy that is gone", 0, dir.listFiles()!!.count { it.extension == "text" })
    }
}
