package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.FieldUnit.*
import org.junit.Assert.*
import org.junit.Test

class ToolsTest {
    @Test fun smallDistancesNeverDisappearIntoZero() {
        assertEquals("0.0000001609344", Mile.convert("0.0000001", Kilometre))
    }

    @Test fun rejectsAmbiguousAndUnboundedNumbers() {
        for (bad in listOf("1e9", "NaN", "1,234", "", "0".repeat(30))) {
            assertNull(Mile.convert(bad, Kilometre))
        }
    }

    @Test fun handlesTemperatureOffsetBothWays() {
        assertEquals("32", Celsius.convert("0", Fahrenheit))
        assertEquals("-40", Fahrenheit.convert("-40", Celsius))
    }

    @Test fun roundsWeightAtTheEnd() {
        assertEquals("45.359237", Pound.convert("100", Kilogram))
    }

    @Test fun spellsWithoutDroppingUnknownSymbols() {
        assertEquals("Sierra Oscar Sierra", spell("sos"))
        assertEquals("Alpha / Zulu", spell("A z"))
        assertNull(spell("A!"))
    }
    @Test fun spellsDigitsWithTheRadioWords() {
        assertEquals("Kilo Niner", spell("k9"))
    }
    @Test fun distanceIsReversible() {
        assertEquals("1.609344", Mile.convert("1", Kilometre))
        assertEquals("1", Kilometre.convert("1.609344", Mile))
    }
}
