package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.FieldUnit.*
import org.junit.Assert.*
import org.junit.Test

class ConverterInputTest {
    @Test fun loneSignOrPointIsIncompleteNotAnError() {
        for (partial in listOf("-", "+", ".", "-.", "+.")) assertTrue(partial, isIncomplete(partial))
        assertFalse(isIncomplete("-1"))
        assertFalse(isIncomplete("1."))
        assertFalse(isIncomplete(""))
        assertNull(Mile.convert("-", Kilometre))
    }

    @Test fun aCommaIsTheDecimalMarkOnlyOnAPhoneWhoseSeparatorIsAComma() {
        assertEquals("1.5", readDecimal("1,5", ','))
        assertEquals("1.5", readDecimal("1.5", ','))
        assertEquals("1.500", readDecimal("1,500", ','))
        assertEquals(".5", readDecimal(",5", ','))
        assertEquals("5.", readDecimal("5,", ','))
        assertEquals("-1.5", readDecimal("-1,5", ','))
        assertNull(readDecimal("1.500,5", ','))
    }

    @Test fun aCommaIsInvalidOnAPhoneWhoseSeparatorIsAPointAndAPointStillWorks() {
        assertEquals("1.5", readDecimal("1.5", '.'))
        assertEquals("-1.5", readDecimal("-1.5", '.'))
        assertNull(readDecimal("1,5", '.'))
        assertNull(readDecimal("1,500", '.'))
        assertNull(readDecimal(",5", '.'))
        assertNull(readDecimal("5,", '.'))
        assertNull(readDecimal("-1,5", '.'))
        assertNull(readDecimal("1.500,5", '.'))
        assertNull(readDecimal("1.5.5", '.'))
    }

    @Test fun theResultLineShowsTheValueAsUnderstood() {
        assertEquals("1,5", understood("1,500", ','))
        assertEquals("1,5", understood("1,5", ','))
        assertEquals("5", understood("5,", ','))
        assertEquals("1.5", understood("1.5", '.'))
        assertNull(understood("1,5", '.'))
    }

    @Test fun radioSpellerSaysDigitsAsWords() {
        assertEquals("Kilo Niner", spell("K9"))
        assertEquals("One Zero", spell("10"))
        assertEquals("Two Three Four Five Six Seven Eight", spell("2345678"))
        assertNull(spell("9!"))
    }
}
