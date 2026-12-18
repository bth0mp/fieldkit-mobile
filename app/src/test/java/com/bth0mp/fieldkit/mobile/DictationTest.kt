package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class DictationTest {
    @Test fun optionalVoiceDownloadIsNotAChatEngine() {
        val phone = Capacity(3_000_000_000, 1_500_000_000, 2_000_000_000, false)
        assertTrue(phone.fit(voiceModel).allowed)
        assertTrue(voiceModel.key.endsWith(".bin"))
        assertFalse(phone.fit(voiceModel.copy(sha = "a".repeat(64))).allowed)
        assertFalse(voiceModel in catalog || voiceModel.isGgufChat())
        assertTrue(voiceModel in setupOptions(null, emptySet()))
        assertFalse(voiceModel in phone.bundle(emptySet()))
        assertFalse(voiceModel in setupOptions(null, setOf(voiceModel.sha)))
    }

    @Test fun onlyAnAudibleBoundedClipCanReachWhisper() {
        assertFalse(audible(ShortArray(7999) { 500 }))
        assertFalse(audible(ShortArray(16000)))
        assertTrue(audible(ShortArray(8000) { -250 }))
        assertTrue(audible(ShortArray(480000) { 300 }))
        assertFalse(audible(ShortArray(480001) { 300 }))
    }

    @Test fun appendWithoutTruncatingOrSending() {
        assertEquals("¿Qué hora es?", mergeDictation("", " ¿Qué hora es? "))
        assertEquals("Guide: 日本語", mergeDictation("Guide:", "日本語"))
        assertEquals("a "+"b".repeat(1498), mergeDictation("a ", "b".repeat(1498)))
        assertNull(mergeDictation("a", "b".repeat(1499)))
        assertNull(mergeDictation("test", "  "))
    }
}
