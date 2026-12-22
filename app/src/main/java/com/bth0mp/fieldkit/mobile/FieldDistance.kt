package com.bth0mp.fieldkit.mobile

import kotlin.math.*

private const val EARTH_KM = 6371.0088
private const val KM_PER_MILE = 1.609344
internal const val POINT_LIMIT = 48
private val decimal = Regex("[+-]?[0-9]{1,3}(?:\\.[0-9]{1,10})?")

private data class Point(val lat: Double, val lon: Double)

private fun point(text: String): Point? {
    if (text.length > POINT_LIMIT) return null
    val parts = text.split(',')
    if (parts.size != 2) return null
    fun degrees(value: String, limit: Double) = value.trim().takeIf(decimal::matches)
        ?.toDoubleOrNull()?.takeIf { abs(it) <= limit }
    return Point(degrees(parts[0], 90.0) ?: return null, degrees(parts[1], 180.0) ?: return null)
}

internal data class DistanceInput(val start: String = "", val end: String = "") {
    fun reverse() = DistanceInput(end, start)

    fun measure(): FieldDistance? {
        val a = point(start) ?: return null
        val b = point(end) ?: return null
        if (a.lat == b.lat && (abs(a.lat) == 90.0 || a.lon == b.lon || abs(a.lon - b.lon) == 360.0)) {
            return FieldDistance(0.0, null)
        }
        val from = Math.toRadians(a.lat)
        val to = Math.toRadians(b.lat)
        val longitudeChange = Math.IEEEremainder(b.lon - a.lon, 360.0)
        val delta = Math.toRadians(longitudeChange)
        // Project onto local axes. Avoid tiny east/west residuals on a meridian or at a pole.
        val east = if (abs(b.lat) == 90.0 || abs(longitudeChange) == 180.0) 0.0 else cos(to) * sin(delta)
        val north = cos(from) * sin(to) - sin(from) * cos(to) * cos(delta)
        val up = sin(from) * sin(to) + cos(from) * cos(to) * cos(delta)
        val horizontal = hypot(east, north)
        val arc = atan2(horizontal, up)
        val bearing = if (abs(a.lat) == 90.0 || horizontal < 1e-12) null
            else (Math.toDegrees(atan2(east, north)) + 360.0) % 360.0
        return FieldDistance(EARTH_KM * arc, bearing)
    }
}

internal fun validPoint(text: String) = point(text) != null

internal data class FieldDistance(val km: Double, val trueDegrees: Double?) {
    val distanceLabel: String get() = when {
        km == 0.0 -> "0 m"
        km < 0.001 -> "<1 m"
        km < 1.0 -> "${(km * 1000).roundToInt()} m"
        else -> String.format(java.util.Locale.US, "%.2f km · %.2f mi", km, km / KM_PER_MILE)
    }
    val bearingLabel: String get() = when {
        trueDegrees != null -> "${trueDegrees.roundToInt() % 360}° true"
        km == 0.0 -> "None · same point"
        else -> "Unavailable from a pole or between opposite or nearly indistinguishable points"
    }
}
