package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import kotlinx.coroutines.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class PdfTextPrepTest {
    private val dir = Files.createTempDirectory("pdf-prep").toFile()
    private val shelf = PdfShelf(dir)
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val asked = mutableListOf<Pair<String, Int>>()

    @After fun clean() { scope.cancel(); dir.deleteRecursively() }

    private fun book(title: String) = shelf.save(title, "%PDF-1.7 $title".byteInputStream()) {}
    private fun prep(supported: Boolean = true, answer: suspend (PdfBook, Int) -> PdfTextBatch = ::answer) =
        PdfTextPrep(shelf, PdfTextStore(dir), scope, supported, Dispatchers.Unconfined) { book, page ->
            asked += book.title to page
            answer(book, page)
        }
    private suspend fun answer(book: PdfBook, page: Int, count: Int = 30) =
        PdfTextBatch(count, pdfRange(page, count).map { PdfPageText(612, 792, "${book.title} text on page $it") })

    @Test fun readsEveryPageOfEveryCopyOnce() {
        val book = book("Ponds")
        val prep = prep()
        assertEquals(listOf(book), prep.waiting)
        assertTrue("nothing is read before it is asked for", asked.isEmpty())
        prep.start()
        assertEquals(listOf("Ponds" to 1, "Ponds" to 13, "Ponds" to 25), asked)
        assertNull(prep.current)
        assertTrue(prep.waiting.isEmpty())
        assertEquals(PdfTextState(30, 30), prep.states[book])
        assertEquals("Ponds text on page 30", searchShelf(prep.sources, "page 30").hits.single().read().body)
        prep.start()
        assertEquals("nothing is read twice", 3, asked.size)
        assertEquals("a new start of the app finds it", 1, prep().sources.size)
    }

    @Test fun aCopyThatCannotBeReadDoesNotStopTheOthers() {
        val bad = book("Bad")
        book("Good")
        var broken = true
        val prep = prep { book, page -> if (book == bad && broken) throw IOException() else answer(book, page) }
        prep.start()
        assertEquals(setOf(bad), prep.failed)
        assertEquals(listOf(bad), prep.waiting)
        assertEquals(1, prep.sources.size)
        broken = false
        prep.start()
        assertTrue(prep.failed.isEmpty() && prep.waiting.isEmpty())
        assertEquals(2, prep.sources.size)
    }

    @Test fun aRequestThatTimesOutCountsAsUnreadable() {
        val slow = book("Slow")
        val prep = prep { _, _ -> withTimeout(1) { awaitCancellation() } }
        runBlocking { prep.start()!!.join() }
        assertEquals(setOf(slow), prep.failed)
    }

    @Test fun pausingKeepsFinishedCopiesAndNothingOfTheUnfinishedOne() {
        val first = book("First")
        val second = book("Second")
        val gate = CompletableDeferred<Unit>()
        var done: PdfBook? = null
        val prep = prep { book, page ->
            if (done == null) done = book
            if (book != done && page > 1) gate.await()
            answer(book, page)
        }
        prep.start()
        assertEquals(setOf(first, second) - done!!, setOf(prep.current))
        assertEquals(40, prep.percent)
        assertNull("one run at a time", prep.start())
        prep.pause()
        assertNull(prep.current)
        assertEquals(1, prep.sources.size)
        assertEquals(1, prep.waiting.size)
        gate.complete(Unit)
        prep.start()
        assertEquals(2, prep.sources.size)
    }

    @Test fun aCopyAddedWhileOneIsReadIsReadToo() {
        book("First")
        var added = false
        val prep = prep { book, page ->
            if (!added) { added = true; book("Later") }
            answer(book, page)
        }
        prep.start()
        assertEquals(2, prep.sources.size)
    }

    @Test fun scansAreNotSearchableAndNotReadAgain() {
        book("Scan")
        val prep = prep { _, _ -> PdfTextBatch(2, List(2) { PdfPageText(612, 792, " ") }) }
        prep.start()
        assertEquals(1, prep.scans)
        assertTrue(prep.sources.isEmpty() && prep.waiting.isEmpty())
    }

    @Test fun pagesThatCannotBeReadAreCountedAndAllOfThemIsAFailure() {
        val some = book("Some")
        val none = book("None")
        val prep = prep { book, _ -> PdfTextBatch(3, List(3) { PdfPageText(612, 792, if (book == some && it == 0) "text" else "", it == 2) }) }
        prep.start()
        assertEquals(PdfTextState(3, 1, 1), prep.states[some])
        assertEquals(1, prep.unread)
        assertEquals("not mistaken for a scan", setOf(none), prep.failed)
        assertEquals(0, prep.scans)
        assertEquals("1 PDF searchable · 1 page could not be read in full", pdfTextStatus(true, 1, 0, 0, 1))
    }

    @Test fun olderAndroidVersionsReadNothing() {
        book("Ponds")
        val prep = prep(supported = false)
        assertNull(prep.start())
        assertTrue(asked.isEmpty() && prep.waiting.isEmpty())
        assertEquals("the copy is still left out of a search", 1, prep.unsearched)
        val readable = prep()
        assertEquals(1, readable.unsearched)
        readable.start()
        assertEquals(0, readable.unsearched)
        assertNull(unsearchedNotice(true, 0))
        assertTrue("PDF reader" in unsearchedNotice(true, 2)!!)
        assertTrue("Android 15" in unsearchedNotice(false, 1)!!)
        assertEquals("Searching inside PDFs needs Android 15 or newer.", pdfTextStatus(false, 0, 1, 0))
        assertNull(pdfTextStatus(false, 0, 0, 0))
        assertEquals("1 PDF searchable · 2 not searchable yet · 1 without text (scanned pages)", pdfTextStatus(true, 1, 2, 1))
    }

    @Test fun anAnswerWithTheWrongNumberOfPagesIsRefused() {
        fun input(size: Int) = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).run {
                writeInt(size)
                repeat(size) { writeInt(612); writeInt(792); writeUTF("page"); writeBoolean(false) }
            }
        }.toByteArray().let { DataInputStream(it.inputStream()) }
        assertEquals(12, input(12).pdfTexts(1..12).size)
        assertTrue(input(12).pdfTexts(1..12).none { it.unread })
        val cut = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).run { writeInt(1); writeInt(612); writeInt(792); writeUTF("x".repeat(PDF_TEXT)); writeBoolean(false) }
        }.toByteArray()
        assertTrue("a page that was cut short is not read in full", DataInputStream(cut.inputStream()).pdfTexts(1..1).single().unread)
        assertThrows(IllegalArgumentException::class.java) { input(11).pdfTexts(1..12) }
        assertThrows(IllegalArgumentException::class.java) { input(-1).pdfTexts(1..12) }
    }
}
