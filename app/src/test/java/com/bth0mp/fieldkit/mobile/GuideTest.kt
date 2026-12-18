package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    @Test fun usefulWithoutSigningInOrDownloadingAnything() {
        val examples = mapOf("turnaround" to "Day hiking", "tent" to "Camping", "flashlight" to "Power outage", "airplane mode" to "Check this phone offline")
        for ((phrase, title) in examples) {
            val guide = guides.single { it.title == title }
            assertTrue(guide.body.contains(phrase, ignoreCase = true))
            assertTrue(guide.body.length in 300..950)
        }
        assertEquals(guides.size, guides.distinctBy { it.title }.size)
    }
    @Test fun suggestsOnlyRelevantGuidesWhenChoosingASource() {
        assertEquals("Power outage", suggestedGuide("What should I do in a power outage?")?.title)
        assertEquals("Day hiking", suggestedGuide("When is my turnaround time for hiking?")?.title)
        assertEquals("Camping", suggestedGuide("Where should I pitch my tent? ")?.title)
        assertNull(suggestedGuide("What is the capital of France?"))
        assertNull(suggestedGuide("What should I do?"))
        assertNull(suggestedGuide("Can I use more power?"))
        assertNull(suggestedGuide(""))
    }
}
