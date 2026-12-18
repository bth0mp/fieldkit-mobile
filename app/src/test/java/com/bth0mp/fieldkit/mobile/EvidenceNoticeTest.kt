package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class EvidenceNoticeTest {
    private val t = Turn("Water?", "Check for wildlife.", "local", "[1] Trail\n[2] Camping", "[1] Check water.\n\n[2] Bring food.", sourceCount = 2)
    @Test fun distinguishMissingAndUnattachedNumbersWithoutClaimingSupport() {
        assertNull(t.copy(excerpt = "").sourceNotice())
        assertEquals("No source numbers in this answer. Check both passages.", t.sourceNotice())
        assertTrue(t.copy(sourceCount = 3).sourceNotice()!!.contains("all three"))
        for (mark in listOf("[3]", "[0]", "[9999999999999999]")) {
            assertTrue(t.copy(answer = "[1] and $mark").sourceNotice()!!.contains("unavailable"))
        }
        assertEquals("Source numbers aren’t proof. Compare with the saved passages.", t.copy(answer = "Wildlife [2]").sourceNotice())
        assertTrue(t.copy(sourceCount = 1).sourceNotice()!!.contains("passage."))
    }
}
