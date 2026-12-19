package com.bth0mp.fieldkit.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PdfReaderTest {
    @Test fun findContinuesTwelvePagesAtATimeFromWhereItStopped() {
        assertEquals(1..12, pdfGroup(1, 30))
        assertEquals(13..24, pdfGroup(13, 30))
        assertEquals(25..30, pdfGroup(25, 30))
        assertNull(pdfGroup(31, 30))
        assertNull(pdfGroup(0, 30))
    }
}
