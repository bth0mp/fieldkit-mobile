package com.bth0mp.fieldkit.mobile

import java.io.*
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfShelfTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = "%PDF-1.7\n%%EOF".toByteArray()
    private fun shelf() = PdfShelf(temp.root, bytes.size.toLong())

    @Test fun searchKeepsOriginalPageNumbersAndNeverReadsBeyondBatch() {
        val seen = mutableListOf<Int>()
        val hits = pdfSearch(4, 100, "Water") { page ->
            seen += page
            when (page) {
                4 -> "WATER tank"
                15 -> "drinking water"
                else -> "x".repeat(PDF_TEXT) + "water"
            }
        }
        assertEquals((4..15).toList(), seen)
        assertEquals(listOf(PdfHit(4, "WATER tank"), PdfHit(15, "drinking water")), hits)
        assertEquals(18..19, pdfRange(18, 19))
        assertThrows(IllegalArgumentException::class.java) { pdfRange(0, 10) }
        assertThrows(IllegalArgumentException::class.java) { pdfRange(11, 10) }
        assertThrows(IOException::class.java) { pdfSearch(1, 2, "a") { throw IOException() } }
    }

    @Test fun pipeRejectsOversizedOrTruncatedPagesAndOutOfRangeHits() {
        fun stream(vararg values: Int): DataInputStream {
            val bytes = ByteArrayOutputStream()
            DataOutputStream(bytes).use { out -> values.forEach(out::writeInt) }
            return DataInputStream(bytes.toByteArray().inputStream())
        }
        assertThrows(IllegalArgumentException::class.java) { stream(SCAN_EDGE + 1, 1).pdfPixels() }
        assertThrows(EOFException::class.java) { stream(1, 1).pdfPixels() }
        assertEquals(4, stream(1, 1, 0).pdfPixels().bytes.size)
        assertThrows(IllegalArgumentException::class.java) { stream(1, 16).pdfHits(4..15) }
        assertThrows(IllegalArgumentException::class.java) { stream(13).pdfHits(4..15) }
        assertTrue(stream(0).pdfHits(4..15).isEmpty())
    }

    @Test fun shelfLimitAndConcurrentListingKeepFilesIntact() {
        repeat(PDF_BOOKS) { index ->
            shelf().save("Map $index", bytes.inputStream()) { assertEquals(index, shelf().books().size) }
        }
        assertThrows(IllegalStateException::class.java) { shelf().save("Full", bytes.inputStream()) {} }
        assertEquals(PDF_BOOKS, shelf().books().size)
    }

    @Test fun textAndRasterAreBounded() {
        assertEquals("a\nb", pdfText(sequenceOf("a", "b")))
        assertEquals(PDF_TEXT - 1, pdfText(sequenceOf("a".repeat(PDF_TEXT - 1) + "🔥")).length)
        assertEquals(1280 to 640, pdfDimensions(4000, 2000))
        assertEquals(1 to 1280, pdfDimensions(1, Int.MAX_VALUE))
        assertThrows(IllegalArgumentException::class.java) { pdfDimensions(-1, 1) }
        assertEquals(SCAN_EDGE to SCAN_EDGE / 2, pdfDimensions(4000, 2000, SCAN_EDGE))
        assertThrows(IllegalArgumentException::class.java) { pdfDimensions(100, 100, SCAN_EDGE + 1) }
    }

    @Test fun finalCancellationAndRestartDiscardOnlyStaging() {
        val old = shelf().save("Old", bytes.inputStream()) {}
        var calls = 0
        assertThrows(CancellationException::class.java) {
            shelf().save("Cancel", bytes.inputStream()) { if (++calls == 3) throw CancellationException() }
        }
        File(temp.root, ".incoming").writeBytes(bytes)
        assertEquals(old, shelf().books().single())
        assertEquals(old.file, temp.root.listFiles()!!.single())
    }

    @Test fun copiesSurviveRestartAndDuplicateTitlesNeverReplace() {
        val first = shelf().save("Atlas", bytes.inputStream()) {}
        val second = shelf().save("Atlas", bytes.inputStream()) {}
        assertNotEquals(first, second)
        assertEquals(setOf(first, second), shelf().books().toSet())
        assertEquals("Atlas", first.title)
        shelf().remove(first)
        assertEquals(second, shelf().books().single())
        assertArrayEquals(bytes, second.file.readBytes())
    }

    @Test fun limitInvalidHeaderCancellationAndFailedReadLeaveOnlyPriorCopy() {
        val old = shelf().save("Old", bytes.inputStream()) {}
        assertThrows(Exception::class.java) { shelf().save("Bad", "not pdf".byteInputStream()) {} }
        assertThrows(Exception::class.java) { shelf().save("Big", (bytes + 0.toByte()).inputStream()) {} }
        assertThrows(Exception::class.java) { shelf().save("../path", bytes.inputStream()) {} }
        assertThrows(IOException::class.java) { shelf().save("Bad", object : InputStream() {
            override fun read(): Int = throw IOException()
        }) {} }
        assertThrows(CancellationException::class.java) {
            shelf().save("Cancel", bytes.inputStream()) { throw CancellationException() }
        }
        assertEquals(old.file, temp.root.listFiles()!!.single())
        assertArrayEquals(bytes, old.file.readBytes())
    }
}
