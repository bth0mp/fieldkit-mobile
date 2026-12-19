package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class RevisitTest {
    @Test fun branchKeepsItsProjectWithoutDuplicatingIdentityOrMetadata() {
        val original = ThreadLog("a", listOf(Turn("q", "a", "m")), title = "named", pinned = true, project = "Workshop")
        val fork = original.revisit(0).branch
        assertEquals("Workshop", fork.project)
        assertNotEquals(original.id, fork.id)
        assertFalse(fork.pinned)
        assertTrue(fork.title.isEmpty())
        assertEquals("named", original.title)
        assertTrue(original.pinned)
    }

    @Test fun revisitCopiesOnlyThePrefixAndOriginalSource() {
        val initial = Turn("start", "answer", "model")
        val target = Turn("next", "more", "model", "Guide", "Evidence")
        val log = ThreadLog("saved", listOf(initial, target, initial))
        val edit = log.revisit(1)
        assertNotEquals(log.id, edit.branch.id)
        assertEquals(listOf(initial), edit.branch.turns)
        assertEquals("next", edit.question)
        assertEquals(Passage("Guide", "Evidence"), edit.source)
        assertEquals(3, log.turns.size)
        assertNull(log.revisit(0).source)
        assertTrue(log.revisit(0).branch.turns.isEmpty())
    }
}
