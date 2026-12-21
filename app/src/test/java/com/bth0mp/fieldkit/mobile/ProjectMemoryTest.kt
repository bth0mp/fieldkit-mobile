package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ProjectMemoryTest {
    private val red = ProjectFact("Gate is red", "survey", 200)
    private val blue = ProjectFact("Gate is blue")

    @Test fun explicitCommitIsolationConflictStaleEditExpiryAndForget() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            val original = a.load()
            val rejected = original + blue
            assertTrue(a.load().isEmpty())
            a.replace(original, listOf(red))
            assertTrue(runCatching { a.replace(original, rejected) }.isFailure)
            assertEquals(listOf("A"), ProjectMemory.scan(root).projects)
            assertEquals(listOf(red), ProjectMemory(root, "A").load())
            assertTrue(ProjectMemory(root, "a").load().isEmpty())
            assertTrue(runCatching { ProjectMemory(root, "") }.isFailure)
            val both = listOf(red, blue)
            a.replace(listOf(red), both)
            assertTrue(red.conflicts(both))
            assertEquals(both, a.load().matching("gate", 199))
            assertTrue(a.load().matching("survey", 200).isEmpty())
            val edit = blue.copy(text = "Gate is green", changed = true)
            a.replace(both, listOf(edit))
            assertTrue(ProjectMemory(root, "A").load().single().changed)
            a.replace(listOf(edit), emptyList())
            assertTrue(ProjectMemory(root, "A").load().matching("green", 100).isEmpty())
        } finally { root.deleteRecursively() }
    }

    // The phone's clock decides what counts as expired, and it can be wrong. So nothing is removed by it.
    @Test fun expiredFactsStayOnFileUntilTheyAreForgotten() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red, blue))
            val file = File(File(root, "project-memory-v1"), fingerprint("A"))
            val before = file.readBytes()
            // red expired 200 ms after 1970, as a fact saved while the clock was wrong would have.
            assertEquals(listOf(red, blue), a.load())
            assertEquals(listOf(red, blue), ProjectMemory(root, "A").load())
            assertArrayEquals(before, file.readBytes())
            assertEquals("an expired fact is still not offered", listOf(blue), a.load().matching("", 1_000_000))
            a.replace(listOf(red, blue), listOf(blue))
            assertEquals(listOf(blue), a.load())
        } finally { root.deleteRecursively() }
    }

    @Test fun aSaveKeepsExpiredFactsAndReplacesOnlyTheEditedOne() {
        val green = ProjectFact("Gate is green", changed = true)
        assertEquals(listOf(red, green), factsAfterSave(listOf(red, blue), blue, green))
        assertEquals(listOf(red, blue, green), factsAfterSave(listOf(red, blue), null, green))
    }

    @Test fun aFullMemoryCountsEveryFactOnFile() {
        val full = List(FACT_LIMIT) { ProjectFact("Fact $it", expires = if (it < 4) 200 else 0) }
        val next = ProjectFact("One more")
        assertNull("no room: nothing is dropped to make some", factsAfterSave(full, null, next))
        assertEquals(full.drop(1) + next, factsAfterSave(full, full.first(), next))
        assertNull("the same fact twice", factsAfterSave(listOf(blue), null, blue))
    }

    @Test fun compareCommonPreferenceChangesWithoutReplacingEitherValue() {
        val metric = ProjectFact("Use metric units")
        val imperial = ProjectFact("Use imperial units")
        assertTrue(metric.conflicts(listOf(metric, imperial)))
        assertFalse(metric.conflicts(listOf(red, metric)))
    }

    @Test fun invalidOrInterruptedReplacementLeavesOriginal() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red))
            assertTrue(runCatching { a.replace(listOf(red), listOf(blue)) { error("cancelled") } }.isFailure)
            assertTrue(runCatching { a.replace(listOf(red), listOf(ProjectFact("x".repeat(501)))) }.isFailure)
            assertEquals(listOf(red), a.load())
        } finally { root.deleteRecursively() }
    }
}
