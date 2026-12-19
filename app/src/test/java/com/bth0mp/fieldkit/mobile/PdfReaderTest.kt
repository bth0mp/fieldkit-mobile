package com.bth0mp.fieldkit.mobile

import java.io.File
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

    @Test fun zoomRendersAgainAtTheScanEdgeAndFitStaysAtTheReaderSize() {
        assertEquals(PDF_EDGE, pdfEdge(false))
        assertEquals(SCAN_EDGE, pdfEdge(true))
        assertTrue(pdfEdge(true) <= SCAN_EDGE)
    }
}
