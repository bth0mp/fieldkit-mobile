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

    @Test fun radioSpellerSaysDigitsAsWords() {
        assertEquals("Kilo Niner", spell("K9"))
        assertEquals("One Zero", spell("10"))
        assertEquals("Two Three Four Five Six Seven Eight", spell("2345678"))
        assertNull(spell("9!"))
    }
}
