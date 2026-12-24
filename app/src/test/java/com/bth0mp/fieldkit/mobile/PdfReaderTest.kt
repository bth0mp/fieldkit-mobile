package com.bth0mp.fieldkit.mobile

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReaderTest {
    @Test fun findContinuesTwelvePagesAtATimeFromWhereItStopped() {
        assertEquals(1..12, pdfGroup(1, 30))
        assertEquals(13..24, pdfGroup(13, 30))
        assertEquals(25..30, pdfGroup(25, 30))
        assertNull(pdfGroup(31, 30))
        assertNull(pdfGroup(0, 30))
    }

    @Test fun reopenedDocumentIsKeptOnlyWhileItsCopyIsOnTheShelf() {
        val copy = PdfBook(File("a.pdf"), "Trail")
        assertTrue(pdfStillOnShelf(null, emptyList()))
        assertTrue(pdfStillOnShelf(copy, listOf(PdfBook(File("b.pdf"), "Map"), copy)))
        assertFalse(pdfStillOnShelf(copy, listOf(PdfBook(File("b.pdf"), "Map"))))
    }

    @Test fun aSearchResultOpensTheReaderAtItsPage() {
        val state = PdfReaderState({ _, _, _ -> error("not asked") }, unconfined())
        state.open(copy, 36)
        assertEquals(36, state.start)
        state.open(copy)
        assertEquals(1, state.start)
    }

    @Test fun zoomRendersAgainAtTheScanEdgeAndFitStaysAtTheReaderSize() {
        assertEquals(PDF_EDGE, pdfEdge(false))
        assertEquals(SCAN_EDGE, pdfEdge(true))
        assertTrue(pdfEdge(true) <= SCAN_EDGE)
    }

    // The fake request suspends on a gate, so the search job is registered before the test finishes it.
    private val copy = PdfBook(File("a.pdf"), "Trail")
    private fun unconfined() = CoroutineScope(Dispatchers.Unconfined)

    @Test fun findTimeoutShowsIncomplete() {
        val gate = CompletableDeferred<Unit>()
        val state = PdfReaderState({ _, _, _ -> gate.await(); withTimeout<PdfResult>(0) { awaitCancellation() } }, unconfined())
        state.open(copy)
        state.setQuery("valve", 1)
        state.search(30)
        assertTrue(state.searching)
        gate.complete(Unit)
        assertTrue(state.failed)
        assertFalse(state.searching)
        assertNull(state.found)
        assertEquals(1, state.cursor)
    }

    @Test fun cancelledFindKeepsTheCursorOnTheSameGroup() {
        val state = PdfReaderState({ _, _, _ -> awaitCancellation() }, unconfined())
        state.open(copy)
        state.setQuery("valve", 1)
        state.search(30)
        assertTrue(state.searching)
        state.cancel()
        assertFalse(state.searching)
        assertFalse(state.failed)
        assertEquals(1, state.cursor)
        assertNull(state.found)
    }

    @Test fun finishedFindGroupMovesTheCursorOn() {
        val gate = CompletableDeferred<PdfResult>()
        val asked = mutableListOf<Int>()
        val state = PdfReaderState({ _, number, _ -> asked += number; gate.await() }, unconfined())
        state.open(copy)
        state.setQuery("valve", 1)
        state.search(30)
        gate.complete(PdfResult(30, hits = listOf(PdfHit(4, "valve"))))
        assertEquals(listOf(1), asked)
        assertEquals(1..12, state.found!!.pages)
        assertEquals(listOf(PdfHit(4, "valve")), state.found!!.hits)
        assertEquals(13, state.cursor)
        assertFalse(state.searching)
    }

    // The real request always suspends first. One that ends or fails at once must not leave Find searching for ever.
    @Test fun aRequestThatEndsAtOnceDoesNotLeaveFindSearching() {
        val quick = PdfReaderState({ _, _, _ -> PdfResult(30, hits = emptyList()) }, unconfined())
        quick.open(copy)
        quick.setQuery("valve", 1)
        quick.search(30)
        assertFalse(quick.searching)
        assertEquals(13, quick.cursor)
        val broken = PdfReaderState({ _, _, _ -> throw java.io.IOException("pipe") }, unconfined())
        broken.open(copy)
        broken.setQuery("valve", 1)
        broken.search(30)
        assertFalse(broken.searching)
        assertTrue(broken.failed)
        broken.search(30)
        assertFalse(broken.searching)
    }

    @Test fun failedZoomedRenderFallsBackToFitOnceAndAFailedFitShowsUnavailable() {
        assertEquals(PdfAfterFailure.FitAgain, pdfAfterFailure(true))
        assertEquals(PdfAfterFailure.Unavailable, pdfAfterFailure(false))
    }

    // The page count comes with the first page that renders. A book whose first page fails has none.
    @Test fun nextStaysAvailableOnAFailedPageWhenTheBookLengthIsNotKnown() {
        assertTrue(pdfNextEnabled(number = 1, pages = 0, failed = true))
        assertTrue(pdfNextEnabled(number = 2, pages = 0, failed = true))
        assertFalse("still loading: wait for the count", pdfNextEnabled(number = 1, pages = 0, failed = false))
        assertTrue(pdfNextEnabled(number = 3, pages = 10, failed = false))
        assertTrue(pdfNextEnabled(number = 3, pages = 10, failed = true))
        assertFalse(pdfNextEnabled(number = 10, pages = 10, failed = false))
        assertFalse("the last page failed: there is no next page", pdfNextEnabled(number = 10, pages = 10, failed = true))
    }
}
