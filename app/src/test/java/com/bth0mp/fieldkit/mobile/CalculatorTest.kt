package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class CalculatorTest {
    private fun keys(text: String) = text.fold(CalculatorState()) { state, key -> state.press(key) }

    @Test fun decimalsAndPrecedence() {
        assertEquals("0.3", keys(".1+.2=").expression)
        assertEquals("13", keys("10-6/3+2.5*2=").expression)
        assertEquals("-8", keys("-12/3*2=").expression)
        assertEquals("7", keys("1--3*2=").expression)
    }

    @Test fun keypadCanContinueOrStartFresh() {
        assertEquals("12", keys("2+4=*2=").expression)
        assertEquals("3", keys("2+4=3").expression)
        assertEquals("", keys("12C<").expression)
    }

    @Test fun errorsLeaveEditableInput() {
        for (input in listOf("", "1+", "1..2", "2**3", "1/0.0", "-", "5/.", "1".repeat(130))) {
            assertNotNull(input, keys("$input=").error)
        }
        val fixed = keys("8/0=<2=")
        assertNull(fixed.error)
        assertEquals("4", fixed.expression)
        assertTrue(keys("1/3=").expression.startsWith("0.333333"))
    }

    @Test fun bothToolsReturnToTools() {
        for (name in listOf("Calculator", "TripList")) {
            assertEquals(Page.Tools, Page.entries.find { it.name == name }?.backTo(Page.Home))
        }
    }
}
