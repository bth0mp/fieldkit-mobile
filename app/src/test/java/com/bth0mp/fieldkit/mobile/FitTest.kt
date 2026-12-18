package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class FitTest {
    private val phone = Capacity(11_000_000_000L, 4_500_000_000L, 8_000_000_000L, false)
    @Test fun knownAndUnknown() {
        assertEquals("Likely fits", phone.fit(catalog.single { it.name == "Qwen3 4B Instruct" }).status)
        assertEquals("Tight on RAM", phone.fit(catalog.single { it.name == "Phi-4 Mini" }).status)
        assertEquals("Ran here", phone.fit(catalog.first(), true, true).status)
        assertEquals("Unknown", phone.fit(catalog.last().copy(size = 0)).status)
        assertFalse(phone.fit(catalog.first().copy(file = "unrelated.gguf")).allowed)
        assertTrue(phone.fit(pictureModel).allowed)
        assertTrue((catalog + pictureModel).all { it.advice().isNotBlank() })
    }
    @Test fun installedFilesNeedNoSecondCopy() {
        val full = phone.copy(disk = 100_000_000)
        assertFalse(full.fit(pictureModel).allowed)
        assertTrue(full.fit(pictureModel, true).allowed)
        assertNotEquals(pictureModel.key, catalog.first().key)
        assertTrue(pictureModel.key.endsWith(".gguf"))
    }
    @Test fun memoryWarningsOverridePreviousSuccess() {
        assertEquals("Low memory now", phone.copy(low = true).fit(catalog.first(), true, true).status)
        assertEquals("Tight on RAM", phone.copy(available = 800_000_000).fit(pictureModel).status)
        assertFalse(phone.copy(total = 2_000_000_000L).fit(pictureModel).allowed)
    }
}
