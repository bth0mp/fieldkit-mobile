package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ResourcesTextTest {
    private val source = File("src/main/java/com/bth0mp/fieldkit/mobile/Resources.kt").readText()

    @Test fun searchHelpDoesNotClaimAThirtyThousandEntryLimit() {
        assertFalse(source.contains("first 30,000 entries"))
        assertTrue(source.contains("checks titles in every entry"))
    }
}
