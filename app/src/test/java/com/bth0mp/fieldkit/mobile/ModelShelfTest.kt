package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ModelShelfTest {
    @Test fun filtersByPublisherFileCapabilityAndLoad() {
        assertTrue(catalog.size >= 14)
        assertTrue(catalog.all { it.matchesModel(it.repo.substringBefore('/')) })
        assertTrue(catalog.first().matchesModel("  low  "))
        assertFalse(catalog.first().matchesModel("image"))
        assertTrue(pictureModel.matchesModel("generation"))
        assertFalse(pictureModel.matchesModel("vision"))
        assertTrue(catalog.any { it.matchesModel("phi-4") })
        assertTrue(catalog.all { it.matchesModel(it.file) })
        assertEquals("Medium", catalog.first { it.name.contains("0.6B · Q4") }.loadLabel())
        assertEquals("High", pictureModel.loadLabel())
    }
    @Test fun directLookupsStayOnTheirTabWithoutNetworkRequests() {
        for (tab in ModelTab.entries) {
            val hit = searchHub("publisher/model", tab).single()
            assertEquals("publisher/model", hit.repo)
            assertEquals(tab, hit.tab)
        }
        assertEquals(setOf("litert-lm"), ModelTab.Text.filters.keys)
        assertEquals(setOf("text-to-speech", "automatic-speech-recognition"), ModelTab.Voice.filters.keys)
        assertEquals(setOf("text-to-image", "image-text-to-text"), ModelTab.Image.filters.keys)
    }
    @Test fun linkIsRestrictedToPublisherPages() {
        assertNull(hubPage("../x"))
        assertNull(hubPage("bad/evil?ref"))
        assertEquals("https://huggingface.co/openai/whisper-tiny", hubPage("openai/whisper-tiny"))
        assertTrue(exploreModels.all { hubPage(it.repo) != null })
        assertTrue(exploreModels.any { it.tab == ModelTab.Image && it.matches("vision") })
        assertTrue(exploreModels.any { it.tab == ModelTab.Voice && it.matches("speech") })
    }
}
