package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.zip.CRC32
import org.junit.Assert.*
import org.junit.Test

class MapsRegionTest {
    private val meta = "#FK1 -10 170 10 180 2025-01-31 CC0 Example\n2 1\n255\n"
    private val pixels = byteArrayOf(1,2,3,-1,0,-1)
    private fun ppm(header: String = meta, data: ByteArray = pixels): ByteArray {
        val body = header.toByteArray() + data
        val crc = CRC32().apply { update(body) }.value
        return "P6\n#%08x\n".format(crc).toByteArray() + body
    }

    @Test fun coldOpenAndPanOffEdge() {
        val region = readRegion(ppm().inputStream())
        assertEquals("CC0 Example", region.credit)
        assertEquals(ppm().size, region.bytes)
        assertTrue(region.covered(0.25, 0.5))
        assertFalse(region.covered(0.75, 0.5))
        assertFalse(region.covered(-0.1, 0.5))
        assertFalse(region.covered(0.1, 1.0))
        assertEquals(172.5, region.longitude(0.25), 0.0)
        assertEquals(5.0, region.latitude(0.25), 0.0)
    }

    @Test fun boundedStrictReader() {
        for (bad in listOf(ppm(meta.replace("2 1", "999999999 999999999")), ppm(meta.replace("170", "181")),
            ppm(meta.replace("01-31", "02-31")), ppm(meta.replace("CC0 Example", "")), ppm(data = ByteArray(5)),
            ppm() + 1.toByte(), ppm().also { it[it.lastIndex] = 2 }, ByteArray(9000) { 65 })) {
            assertThrows(Exception::class.java) { readRegion(bad.inputStream()) }
        }
    }

    @Test fun rejectedOrCanceledImportsNeverReplaceAValidMap() {
        val file = File.createTempFile("area", ".ppm", File("."))
        try {
            installRegion(file, ppm().inputStream(), {}, { it })
            val bad = ppm().apply { this[lastIndex] = 4 }
            assertThrows(IllegalArgumentException::class.java) { installRegion(file, bad.inputStream(), {}, { it }) }
            assertThrows(IllegalStateException::class.java) {
                installRegion(file, ppm().inputStream(), { error("canceled") }, { it })
            }
            assertThrows(IllegalStateException::class.java) {
                installRegion(file, ppm().inputStream(), {}, { error("cannot render") })
            }
            assertArrayEquals(ppm(), file.readBytes())
        } finally { file.delete() }
    }

    @Test fun cancellationWithCompletePendingFilePreservesOnlyThePriorRegion() {
        val file = File.createTempFile("area", ".ppm", File("."))
        val pending = File(file.parentFile, file.name + ".pending")
        val sibling = File(file.parentFile, file.name + ".journal.pending")
        val replacement = ppm(meta.replace("Example", "Replacement"))
        try {
            file.writeBytes(ppm())
            sibling.writeBytes(pixels)
            assertThrows(java.util.concurrent.CancellationException::class.java) {
                installRegion(file, replacement.inputStream(), {
                    if (pending.length() == replacement.size.toLong()) {
                        assertArrayEquals(replacement, pending.readBytes())
                        throw java.util.concurrent.CancellationException()
                    }
                }, { it })
            }
            assertArrayEquals(ppm(), file.readBytes())
            assertEquals("CC0 Example", file.inputStream().use { readRegion(it) }.credit)
            assertFalse(pending.exists())
            assertArrayEquals(pixels, sibling.readBytes())
        } finally { pending.delete(); sibling.delete(); file.delete() }
    }

    @Test fun cancelWinsAtFinalCheckEvenIfTheCheckReturnsNormally() {
        val file = File.createTempFile("area", ".ppm", File("."))
        val pending = File(file.parentFile, file.name + ".pending")
        val replacement = ppm(meta.replace("Example", "Replacement"))
        val gate = MapImport()
        try {
            file.writeBytes(ppm())
            assertThrows(java.util.concurrent.CancellationException::class.java) {
                installRegion(file, replacement.inputStream(), {
                    if (pending.length() == replacement.size.toLong()) assertTrue(gate.cancel())
                }, { it }, gate)
            }
            assertArrayEquals(ppm(), file.readBytes())
            assertFalse(pending.exists())
        } finally { pending.delete(); file.delete() }
    }

    @Test fun lateCancelCannotUndoCommitOrChangeItsResult() {
        val file = File.createTempFile("area", ".ppm", File("."))
        val replacement = ppm(meta.replace("Example", "Replacement"))
        lateinit var gate: MapImport
        gate = MapImport {
            assertFalse(gate.cancel())
            assertArrayEquals(ppm(), file.readBytes())
        }
        try {
            file.writeBytes(ppm())
            val region = installRegion(file, replacement.inputStream(), {}, { it }, gate)
            assertFalse(gate.cancel())
            assertEquals("CC0 Replacement", region.credit)
            assertArrayEquals(replacement, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun cancelDuringChunkedWriteStopsBeforeAllPixelsAreWritten() {
        val file = File.createTempFile("area", ".ppm", File("."))
        val pending = File(file.parentFile, file.name + ".pending")
        val replacement = ppm(meta.replace("2 1", "256 256"), ByteArray(256 * 256 * 3))
        val gate = MapImport()
        try {
            file.writeBytes(ppm())
            assertThrows(java.util.concurrent.CancellationException::class.java) {
                installRegion(file, replacement.inputStream(), {
                    if (pending.length() in 1L until replacement.size.toLong()) assertTrue(gate.cancel())
                }, { it }, gate)
            }
            assertArrayEquals(ppm(), file.readBytes())
            assertFalse(pending.exists())
        } finally { pending.delete(); file.delete() }
    }

    @Test fun interruptedReplacementKeepsPriorArea() {
        val file = File.createTempFile("map", ".ppm", File("."))
        try {
            replaceMapFile(file) { it.write(ppm()) }
            assertThrows(Exception::class.java) { replaceMapFile(file) { it.write(1); error("cancel") } }
            assertTrue(file.inputStream().use { readRegion(it) }.covered(0.0,0.0))
        } finally { file.delete() }
    }
}
