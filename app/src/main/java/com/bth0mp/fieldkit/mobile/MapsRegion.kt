package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32

internal class MapsRegion(
    val south: Double, val west: Double, val north: Double, val east: Double,
    val date: LocalDate, val credit: String, val width: Int, val height: Int,
    private val header: ByteArray, val rgb: ByteArray
) {
    val bytes get() = header.size + rgb.size
    fun write(out: OutputStream, checkActive: () -> Unit) {
        out.write(header)
        for (offset in rgb.indices step 32768) {
            checkActive()
            out.write(rgb, offset, minOf(32768, rgb.size - offset))
        }
    }
    fun longitude(x: Double) = west + x * (east - west)
    fun latitude(y: Double) = north - y * (north - south)
    fun covered(x: Double, y: Double): Boolean {
        if (!(x >= 0 && x < 1 && y >= 0 && y < 1)) return false
        val offset = ((y * height).toInt() * width + (x * width).toInt()) * 3
        return rgb[offset].toInt() != -1 || rgb[offset + 1].toInt() != 0 || rgb[offset + 2].toInt() != -1
    }
}

// Cancel and commit compete once, without blocking the UI on disk I/O.
internal class MapImport(private val onCommit: (MapImport) -> Unit = {}) {
    private enum class State { OPEN, CANCELED, COMMITTING }
    private val state = AtomicReference(State.OPEN)

    fun cancel() = state.compareAndSet(State.OPEN, State.CANCELED)

    fun checkActive() {
        if (state.get() == State.CANCELED) throw CancellationException("Import canceled")
    }

    fun beginCommit() {
        if (!state.compareAndSet(State.OPEN, State.COMMITTING)) throw CancellationException("Import closed")
        onCommit(this)
    }
}

internal fun <T> installRegion(
    target: java.io.File, stream: InputStream, checkActive: () -> Unit,
    prepare: (MapsRegion) -> T, gate: MapImport = MapImport()
): T {
    fun checkpoint() { checkActive(); gate.checkActive() }
    val region = stream.use { readRegion(it, ::checkpoint) }
    checkpoint()
    val display = prepare(region)
    checkpoint()
    replaceMapFile(target, beforeCommit = {
        checkActive()
        gate.beginCommit()
    }) { region.write(it, ::checkpoint) }
    return display
}

// P6 is uncompressed: no image decoder, embedded paths, SQL, archives or unbounded metadata.
internal fun readRegion(stream: InputStream, checkActive: () -> Unit = {}): MapsRegion {
    val input = DataInputStream(stream.buffered())
    fun line(): String = buildString {
        while (true) {
            val c = input.read()
            if (c == 10) break
            require(c in 32..126 && length < 320)
            append(c.toChar())
        }
    }
    require(line() == "P6")
    val checksum = line().also { require(it.matches(Regex("#[a-fA-F0-9]{8}"))) }
    val metadata = line()
    val fields = metadata.split(' ', limit = 7)
    require(fields.size == 7 && fields[0] == "#FK1" && fields[6].isNotBlank())
    require(validPoint("${fields[1]},${fields[2]}") && validPoint("${fields[3]},${fields[4]}"))
    val (s, w, n, e) = fields.subList(1, 5).map { it.toDouble() }
    require(s < n && w < e)
    val date = LocalDate.parse(fields[5])
    require(fields[5].length == 10 && date.year > 0)
    val size = line()
    require(size.matches(Regex("[0-9]{1,4} [0-9]{1,4}")) && line() == "255")
    val (width, height) = size.split(' ').map { it.toInt() }
    require(width in 1..2048 && height in 1..2048 && width * height <= 1_048_576)
    val bodyHeader = "$metadata\n$size\n255\n".toByteArray()
    val crc = CRC32().apply { update(bodyHeader) }
    val pixels = ByteArray(width * height * 3)
    for (offset in pixels.indices step 32768) {
        checkActive()
        val count = minOf(32768, pixels.size - offset)
        input.readFully(pixels, offset, count)
        crc.update(pixels, offset, count)
    }
    require(crc.value == checksum.drop(1).toLong(16) && input.read() == -1)
    return MapsRegion(s, w, n, e, date, fields[6], width, height,
        "P6\n$checksum\n".toByteArray() + bodyHeader, pixels)
}
