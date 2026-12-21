package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class IndexProgressTest {
    @Test fun noEstimateBeforeTwentySecondsOrFivePercent() {
        assertNull(timeLeft(19_999, 50, 100))
        assertNull(timeLeft(60_000, 4, 100))
        assertEquals("about 19 min left", timeLeft(60_000, 5, 100))
    }

    @Test fun estimateIsTheRemainingTimeAtThisPace() {
        // 80 s for 10 of 100 entries: 720 s, which is 12 minutes, still to go.
        assertEquals("about 12 min left", timeLeft(80_000, 10, 100))
    }

    @Test fun finishedOrInconsistentProgressHasNoEstimate() {
        assertNull(timeLeft(60_000, 100, 100))
        assertNull(timeLeft(60_000, 120, 100))
        assertNull(timeLeft(60_000, 0, 100))
    }

    @Test fun longEstimatesAreInHoursOrAsADayNotAbsurdNumbers() {
        // 474 s for 5 %: about 150 minutes left, shown in hours.
        assertEquals("about 3 h left", timeLeft(474_000, 5, 100))
        // 5,000 s for 5 %: about 26 hours left, shown as a day.
        assertEquals("more than a day left", timeLeft(5_000_000, 5, 100))
    }

    @Test fun percentRisesSteadilyWithPosition() {
        val values = (0..100 step 5).map { indexProgress(0, it, 0, 100, 0).percent }
        assertEquals((0..100 step 5).toList(), values)
        assertEquals(100, indexProgress(0, 150, 0, 100, 0).percent)
    }

    @Test fun resumedBuildEstimatesFromItsOwnPace() {
        // Resumed at entry 50 of 100. 10 of the 50 left were done in 80 s: 320 s, about 6 minutes, to go.
        val progress = indexProgress(articles = 60, entry = 60, startEntry = 50, total = 100,
            elapsedNanos = 80_000_000_000L)
        assertEquals(60, progress.percent)
        assertEquals("about 6 min left", progress.left)
        assertEquals("60 articles · 60% · about 6 min left", progress.summary)
    }
}
