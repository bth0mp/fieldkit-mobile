package com.bth0mp.fieldkit.mobile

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
            assertEquals(listOf("A"), ProjectMemory.projects(root))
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
