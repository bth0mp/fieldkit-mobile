package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.FieldUnit.*
import org.junit.Assert.*
import org.junit.Test

class FieldUnitsTest {
    @Test fun commonLengthsAndMasses() {
        assertEquals("2.54", Inch.convert("1", Centimetre))
        assertEquals("12", Foot.convert("1", Inch))
        assertEquals("3", Yard.convert("1", Foot))
        assertEquals("1852", NauticalMile.convert("1", Metre))
        assertEquals("16", Pound.convert("1", Ounce))
        assertEquals("28.349523125", Ounce.convert("1", Gram))
        assertEquals("0.000001", Milligram.convert("1", Kilogram))
    }

    @Test fun liquidVolumesAreNotInterchangeable() {
        assertEquals("3.785411784", UsGallon.convert("1", Litre))
        assertEquals("4.54609", ImperialGallon.convert("1", Litre))
        assertEquals("128", UsGallon.convert("1", UsFluidOunce))
        assertEquals("160", ImperialGallon.convert("1", ImperialFluidOunce))
        assertEquals("500", Litre.convert("+.5", Millilitre))
        assertNull(Ounce.convert("1", UsFluidOunce))
    }

    @Test fun pressureSupportsWeatherAndTyres() {
        assertEquals("1013.25", Atmosphere.convert("1", Hectopascal))
        assertEquals("100", Bar.convert("1", Kilopascal))
        assertEquals("100", Hectopascal.convert("1", Pascal))
        assertEquals(14.69595, Atmosphere.convert("1", Psi)!!.toDouble(), 0.00001)
    }

    @Test fun searchPrioritizesSymbolsAndKeepsAmbiguitiesVisible() {
        assertEquals(Metre, findUnits("m").first())
        assertEquals(Pound, findUnits(" LBS ").single())
        assertEquals(Hectopascal, findUnits("mbar").single())
        assertEquals(Foot, findUnits("feet").single())
        assertEquals(setOf(UsGallon, ImperialGallon), findUnits("gal").toSet())
        assertEquals(setOf(UsFluidOunce, ImperialFluidOunce), findUnits("fl oz").toSet())
        assertTrue(findUnits("no match").isEmpty())
        assertTrue(findUnits("gal", Pound).isEmpty())
        assertEquals(listOf(Fahrenheit), findUnits("", Celsius))
    }

    @Test fun changingDimensionPicksCompatibleTargetAndSwapKeepsValue() {
        val initial = Conversion(input = "2")
        val chosen = initial.withSource(UsGallon)
        assertEquals(Litre, chosen.to)
        assertEquals("7.570823568", chosen.answer)
        assertEquals(Litre, chosen.withSource(ImperialGallon).to)
        assertEquals(UsGallon, chosen.withSource(Litre).to)
        assertEquals("2", chosen.swap().input)
        assertEquals(chosen, chosen.swap().swap())
        assertEquals(Conversion(input = "2"), initial)
    }

    @Test fun browsingWithoutChoosingDoesNotReplaceEitherUnitOrInput() {
        val current = Conversion(Foot, Inch, "-12.3")
        assertTrue(Yard in findUnits("yd", current.from))
        assertTrue(findUnits("x".repeat(UNIT_QUERY_LIMIT + 1), current.from).isEmpty())
        assertEquals(Conversion(Foot, Inch, "-12.3"), current)
        assertEquals("-147.6", current.answer)
        assertNull(current.copy(input = "1".repeat(10000)).answer)
    }

    @Test fun allChoicesHaveInversesAndRejectOversizedValues() {
        for (from in FieldUnit.entries) {
            val targets = findUnits("", from)
            assertTrue(targets.isNotEmpty())
            assertFalse(from in targets)
            assertTrue(from.convert("1".repeat(18), targets.first()) != null)
            assertNull(from.convert("1".repeat(19), targets.first()))
            for (to in targets) {
                val result = from.convert("1", to)!!
                assertTrue(result.toDouble() != 0.0)
                if (from.group == UnitGroup.Temperature) {
                    assertEquals("-40", from.convert("-40", to))
                } else {
                    val reverse = to.convert("1", from)!!
                    assertEquals(1.0, result.toDouble() * reverse.toDouble(), 1e-12)
                }
            }
        }
    }
}
