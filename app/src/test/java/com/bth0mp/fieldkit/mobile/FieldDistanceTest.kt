package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class FieldDistanceTest {
    @Test fun doesNotInventABearingForEquivalentLocationsOrOppositePoints() {
        for (input in listOf(DistanceInput("10,180", "10,-180"), DistanceInput("-90,0", "-90,120"))) {
            assertEquals(0.0, input.measure()!!.km, 0.0)
            assertNull(input.measure()!!.trueDegrees)
        }
        val opposite = DistanceInput("31,20", "-31,-160").measure()!!
        assertEquals(20015.114, opposite.km, 0.001)
        assertNull(opposite.trueDegrees)
        val polar = DistanceInput("90,10", "89,30")
        assertNull(polar.measure()!!.trueDegrees)
        assertEquals(0.0, polar.reverse().measure()!!.trueDegrees!!, 0.001)
    }

    @Test fun usesGreatCircleRatherThanFlatMapOrConstantBearing() {
        val result = DistanceInput("+45, 0", "45,90").measure()!!
        assertEquals(6671.705, result.km, 0.001)
        assertEquals(54.736, result.trueDegrees!!, 0.001)
        val short = DistanceInput("0,0", "-0.00001,0").measure()!!
        assertEquals(0.001112, short.km, 0.000001)
        assertEquals(180.0, short.trueDegrees!!, 0.001)
    }

    @Test fun rejectsInvalidAndOversizedPairsInsteadOfClippingOrWrapping() {
        for (bad in listOf("", "90.0001,0", "-91,0", "0,-180.1", "0,181", "1,2,3", "NaN,0",
            "0,Infinity", "0,2e1", "40N,20W", "0,0.", "0,0" + " ".repeat(50))) {
            assertNull(bad, DistanceInput(bad, "0,0").measure())
            assertNull(bad, DistanceInput("0,0", bad).measure())
        }
    }

    @Test fun labelsUnitsAndWrapsRoundedNorth() {
        val crossing = DistanceInput("0,179.5", "0,-179.5").measure()!!
        assertEquals("111.20 km · 69.09 mi", crossing.distanceLabel)
        assertEquals("0° true", DistanceInput("0,0", "1,-0.001").measure()!!.bearingLabel)
        assertEquals("<1 m", DistanceInput("0,0", "0,0.000001").measure()!!.distanceLabel)
    }

    @Test fun shortestArcCrossesDateLineInBothDirections() {
        val route = DistanceInput("0, 179.5", "0,-179.5")
        val result = route.measure()!!
        assertEquals(111.195, result.km, 0.001)
        assertEquals(90.0, result.trueDegrees!!, 0.001)
        assertEquals(270.0, route.reverse().measure()!!.trueDegrees!!, 0.001)
        assertEquals(route, route.reverse().reverse())
        assertNull(DistanceInput().measure())
        assertNull(route.copy(end = "0,").measure())
    }
}
