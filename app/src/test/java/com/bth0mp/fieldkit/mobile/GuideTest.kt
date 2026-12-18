package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    @Test fun newShelfHasNoSampleAnswers() {
        assertTrue(localSources(emptyList(), false).isEmpty())
        assertTrue(guideSites.isNotEmpty())
    }
    @Test fun toolsKeepOnlyFieldUtilities() {
        assertEquals(setOf(Page.Codes, Page.Signal, Page.Units, Page.Sensors, Page.Distance),
            Page.entries.filter { it.backTo(Page.Home) == Page.Tools }.toSet())
    }
}
