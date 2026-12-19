package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class MapsLocationTest {
    // The phone's wall clock and the GPS time are not inputs, so neither can make a reading stale or fresh.
    @Test fun aReadingFreshWhenItArrivesStaysUsable() {
        assertTrue(readingUsable(5f, fixMs = 1_000, nowMs = 31_000, latitude = 45.2, longitude = -122.6))
        assertFalse(readingUsable(5f, fixMs = 1_000, nowMs = 31_001, latitude = 45.2, longitude = -122.6))
    }

    @Test fun unusableWithoutAStampAccuracyOrValidPoint() {
        assertFalse(readingUsable(5f, fixMs = 0, nowMs = 10, latitude = 45.0, longitude = -122.0))
        assertFalse(readingUsable(Float.NaN, fixMs = 1_000, nowMs = 2_000, latitude = 45.0, longitude = -122.0))
        assertFalse(readingUsable(-1f, fixMs = 1_000, nowMs = 2_000, latitude = 45.0, longitude = -122.0))
        assertFalse(readingUsable(5f, fixMs = 1_000, nowMs = 2_000, latitude = 91.0, longitude = -122.0))
        assertFalse(readingUsable(5f, fixMs = 1_000, nowMs = 2_000, latitude = 45.0, longitude = 181.0))
    }

    @Test fun approximatePositionShowsFewerDecimalsAndIsNotCalledASnapshot() {
        assertEquals("45.1234568,-122.9876543", coordinateText(45.123456789, -122.987654321, approximate = false))
        assertEquals("45.123,-122.988", coordinateText(45.123456789, -122.987654321, approximate = true))
        assertEquals("Snapshot · not live", positionTitle(approximate = false))
        assertEquals("Approximate position", positionTitle(approximate = true))
        assertEquals("Save GPS snapshot with name", saveLabel(approximate = false))
        assertEquals("Save approximate position with name", saveLabel(approximate = true))
    }

    @Test fun waitIsNinetySecondsAndCountsDownToZero() {
        assertEquals(90_000L, GPS_WAIT_MS)
        assertEquals(90, gpsSecondsLeft(startMs = 0, nowMs = 0))
        assertEquals(89, gpsSecondsLeft(startMs = 0, nowMs = 1_000))
        assertEquals(1, gpsSecondsLeft(startMs = 0, nowMs = 89_500))
        assertEquals(0, gpsSecondsLeft(startMs = 0, nowMs = 90_000))
        assertEquals(0, gpsSecondsLeft(startMs = 0, nowMs = 120_000))
    }
}
