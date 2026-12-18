package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class OrganizeTest {
    private val first = ThreadLog("a", listOf(Turn("Original", "A", "M"), Turn("Next", "B", "M")))
    @Test fun organizeWithoutChangingPrompts() {
        val second = first.copy(id = "b")
        val edited = first.organized("  Repair kit  ", true)
        assertEquals("Repair kit", edited.label)
        assertEquals(first.turns, edited.turns)
        assertEquals(listOf(edited, second), listOf(second, edited).pinnedFirst())
        assertEquals(0, searchTurns(listOf(edited), "repair").single().index)
        assertEquals("Original", edited.organized("  ", false).label)
        assertFalse(edited.revisit(1).branch.pinned)
        assertThrows(IllegalArgumentException::class.java) { first.organized("x".repeat(81), true) }
    }
    @Test fun projectsFilterBeforeSearchingAndNeverLeakIntoPrompts() {
        val a = first.organized("Water", true, "  Field notes  ")
        val b = first.copy(id = "b").organized("Travel", false, "Route")
        val logs = listOf(a, b, first.copy(id = "c"))
        assertEquals(listOf("Field notes", "Route"), logs.projects())
        assertEquals(a, searchTurns(logs.inProject("Field notes"), "Original").single().log)
        assertEquals(logs, logs.inProject(null))
        assertEquals("", a.organized("Water", false, "").project)
        assertEquals(first.turns, a.turns)
        assertThrows(IllegalArgumentException::class.java) { first.organized("", true, "z".repeat(41)) }
    }
}
