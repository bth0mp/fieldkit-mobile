package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ToolsTest {
    @Test fun rejectsAmbiguousAndUnboundedNumbers() {
        for (bad in listOf("1e9", "NaN", "1,234", "", "0".repeat(30))) {
            assertNull(Pairing.Miles.convert(bad, false))
        }
    }

    @Test fun handlesTemperatureOffsetBothWays() {
        assertEquals("32", Pairing.Degrees.convert("0", false))
        assertEquals("-40", Pairing.Degrees.convert("-40", true))
    }

    @Test fun roundsWeightAtTheEnd() {
        assertEquals("45.359237", Pairing.Pounds.convert("100", false))
    }

    @Test fun spellsWithoutDroppingUnknownSymbols() {
        assertEquals("Sierra Oscar Sierra", spell("sos"))
        assertEquals("Alpha / Zulu", spell("A z"))
        assertNull(spell("A!"))
    }
    @Test fun distanceIsReversible() {
        assertEquals("1.609344", Pairing.Miles.convert("1", false))
        assertEquals("1", Pairing.Miles.convert("1.609344", true))
    }
}
