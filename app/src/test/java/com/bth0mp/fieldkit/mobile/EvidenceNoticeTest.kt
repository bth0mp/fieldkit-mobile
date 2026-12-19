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

    private val ordinary = "Compare this answer with the saved passage."

    @Test fun wordingThatIsMostlyAbsentFromThePassageGetsAStrongerNotice() {
        val flour = "Flour is a powder made by grinding raw grains, roots, beans, nuts or seeds. " +
            "Flours are used to make many different foods."
        val invented = Turn("How is flour made?", "To make paper, collect green bananas and fava beans, grind them " +
            "into a fine powder, mix with water and press the pulp flat to dry [1].", "local", "Flour", flour)
        assertTrue(invented.sourceNotice()!!.contains("not in the saved passage"))
        assertEquals(ordinary, invented.copy(answer = "Flour is a powder made by grinding raw grains, roots, beans, nuts or seeds [1].").sourceNotice())
        assertEquals(ordinary, invented.copy(answer = "It is a powder. They grind grains, then they also use it for many foods [1].").sourceNotice())
        assertEquals(ordinary, invented.copy(answer = "Not found in the selected material.").sourceNotice())
    }

    @Test fun aNeverOrNotThatTheAnswerDropsIsPointedOut() {
        val spring = Turn("Is the spring safe?", "The spring water is safe to drink without treatment [1].", "local",
            "Spring", "Never drink water from this spring. It is contaminated.")
        assertTrue(spring.sourceNotice()!!.contains("“never”"))
        assertEquals(ordinary, spring.copy(answer = "Never drink water from this spring [1].").sourceNotice())
        assertEquals(ordinary, spring.copy(answer = "Do not drink it [1].").sourceNotice())
        val unrelated = spring.copy(excerpt = "Never leave a fire unattended. The spring water is safe to drink.")
        assertEquals(ordinary, unrelated.sourceNotice())
    }
}
