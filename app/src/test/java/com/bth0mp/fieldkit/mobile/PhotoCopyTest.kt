package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhotoCopyTest {
    @Test fun cropUsesOrientedLongAxisAndKeepsOddTrailingEdge() {
        assertEquals(PhotoSquare(0, 0, 257), PhotoAnchor.Start.square(512, 257))
        assertEquals(PhotoSquare(127, 0, 257), PhotoAnchor.Center.square(512, 257))
        assertEquals(PhotoSquare(255, 0, 257), PhotoAnchor.End.square(512, 257))
        assertEquals(PhotoSquare(0, 255, 257), PhotoAnchor.End.square(257, 512))
        assertEquals(PhotoSquare(0, 0, 384), PhotoAnchor.Center.square(384, 384))
        assertThrows(IllegalArgumentException::class.java) { PhotoAnchor.Start.square(0, 10) }
        assertThrows(IllegalArgumentException::class.java) { PhotoAnchor.End.square(1, Int.MAX_VALUE) }
    }

    @Test fun shortReadsPreserveExactInputAndOversizeNeverReachesDecode() {
        val bytes = ByteArray(65537) { it.toByte() }
        val target = ByteArray(bytes.size)
        assertEquals(bytes.size, runBlocking { readPhoto(bytes.inputStream(), target) })
        assertArrayEquals(bytes, target)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { readPhoto(bytes.inputStream(), ByteArray(65536)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { readPhoto(byteArrayOf().inputStream(), target) }
        }
    }

    @Test fun cancellationClosesProviderAndDoesNotReturnPartialPhoto() {
        var closed = false
        val input = object : ByteArrayInputStream(ByteArray(65537)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos > 0) throw CancellationException()
                return super.read(b, off, len)
            }
            override fun close() { closed = true }
        }
        assertThrows(CancellationException::class.java) { runBlocking { readPhoto(input, ByteArray(65537)) } }
        assertTrue(closed)
    }
}
