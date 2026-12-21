package com.bth0mp.fieldkit.mobile

import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPageServiceTest {
    @Test fun failedPageAnswerEndsQuietlyWhenMemoryRunsOut() {
        var ran = false
        pdfReply { ran = true; throw OutOfMemoryError("page") }
        assertTrue(ran)
        pdfReply { throw IllegalStateException("bad page") }
    }
}
