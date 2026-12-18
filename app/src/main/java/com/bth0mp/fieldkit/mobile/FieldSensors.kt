package com.bth0mp.fieldkit.mobile

import java.util.Locale
import kotlin.math.*

internal data class SensorSample(
    val millis: Long, val accuracy: Int, val x: Double, val y: Double = 0.0, val z: Double = 0.0
) {
    val length get() = sqrt(x * x + y * y + z * z)

    // Natural device axes to right, top and face of the current display.
    fun screen(turn: Int) = when (turn) {
        1 -> copy(x = -y, y = x)
        2 -> copy(x = -x, y = -y)
        3 -> copy(x = y, y = -x)
        else -> this
    }
}

internal enum class Channel { Motion, Magnetic, Air }

// Owned by one foreground interval. Callbacks and display ticks run on the main thread.
internal class SensorSession(private val started: Long, registered: Set<Channel>) {
    private val samples = registered.associateWith { SensorSample(-1, 0, 0.0) }.toMutableMap()

    fun accept(channel: Channel, sample: SensorSample) {
        val previous = samples[channel] ?: return
        if (sample.millis >= started && sample.millis >= previous.millis) samples[channel] = sample
    }

    fun read(now: Long, turn: Int) = fieldReadings(now, turn,
        samples[Channel.Motion], samples[Channel.Magnetic], samples[Channel.Air])

    fun close() = samples.clear()
}

internal data class Instrument(val status: String, val value: String? = null)
internal data class FieldReadings(val compass: Instrument, val level: Instrument, val pressure: Instrument)

private fun quality(accuracy: Int) = when (accuracy) {
    3 -> "High"
    2 -> "Medium"
    1 -> "Low"
    else -> "Unreliable"
}

private fun SensorSample.problem(now: Long): Instrument? = when {
    millis < 0 -> Instrument("Waiting for a reading")
    now - millis !in 0..2000L -> Instrument("No recent reading")
    accuracy !in 1..3 -> Instrument("Unreliable")
    else -> null
}

private fun slope(component: Double, length: Double): String {
    val degrees = Math.toDegrees(asin((component / length).coerceIn(-1.0, 1.0)))
    return if (abs(degrees) < 0.05) "0.0°" else String.format(Locale.US, "%+.1f°", degrees)
}

private fun heading(a: SensorSample, m: SensorSample): Instrument {
    if (abs(a.millis - m.millis) > 500) return Instrument("Waiting for matching readings")
    if (a.z < 0.85 * a.length) return Instrument("Hold the phone flatter, face up")
    if (m.length !in 15.0..80.0) return Instrument("Check for magnetic interference")
    // East is magnetic field cross up. Project north and east onto screen top.
    val ex = m.y * a.z - m.z * a.y
    val ey = m.z * a.x - m.x * a.z
    val ez = m.x * a.y - m.y * a.x
    if (sqrt(ex * ex + ey * ey + ez * ez) < 3 * a.length) return Instrument("Weak horizontal field")
    val ny = (a.z * ex - a.x * ez) / a.length
    val degrees = (Math.toDegrees(atan2(ey, ny)).roundToInt() + 360) % 360
    val point = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(degrees + 22) / 45 % 8]
    return Instrument(quality(min(a.accuracy, m.accuracy)), "$degrees° $point")
}

internal fun fieldReadings(
    now: Long, turn: Int, acceleration: SensorSample?, magnet: SensorSample?, air: SensorSample?
): FieldReadings {
    val a = acceleration?.screen(turn)
    val m = magnet?.screen(turn)
    val level = when {
        a == null -> Instrument("Accelerometer unavailable")
        else -> a.problem(now) ?: when {
            a.length !in 9.0..10.6 -> Instrument("Hold still")
            a.z <= 0 -> Instrument("Turn face up")
            else -> Instrument(quality(a.accuracy), "Right edge ${slope(a.x, a.length)} · Top edge ${slope(a.y, a.length)}")
        }
    }
    val compass = when {
        m == null -> Instrument("Magnetometer unavailable")
        a == null || level.value == null -> level
        else -> m.problem(now) ?: heading(a, m)
    }
    val pressure = when {
        air == null -> Instrument("Barometer unavailable")
        else -> air.problem(now) ?: if (air.x in 100.0..1200.0) {
            Instrument(quality(air.accuracy), String.format(Locale.US, "%.1f hPa", air.x))
        } else Instrument("Outside supported pressure range")
    }
    return FieldReadings(compass, level, pressure)
}
