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
            val original = a.load(0)
            val rejected = original + blue
            assertTrue(a.load(0).isEmpty())
            a.replace(original, listOf(red))
            assertTrue(runCatching { a.replace(original, rejected) }.isFailure)
            assertEquals(listOf("A"), ProjectMemory.scan(root).projects)
            assertEquals(listOf(red), ProjectMemory(root, "A").load(0))
            assertTrue(ProjectMemory(root, "a").load(0).isEmpty())
            assertTrue(runCatching { ProjectMemory(root, "") }.isFailure)
            val both = listOf(red, blue)
            a.replace(listOf(red), both)
            assertTrue(red.conflicts(both))
            assertEquals(both, a.load(199).matching("gate", 199))
            assertTrue(a.load(0).matching("survey", 200).isEmpty())
            val edit = blue.copy(text = "Gate is green", changed = true)
            a.replace(both, listOf(edit))
            assertTrue(ProjectMemory(root, "A").load(0).single().changed)
            a.replace(listOf(edit), emptyList())
            assertTrue(ProjectMemory(root, "A").load(0).matching("green", 100).isEmpty())
        } finally { root.deleteRecursively() }
    }

    private val day = 86_400_000L

    @Test fun expiredFactStaysOnFileUntilThirtyDaysPast() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red, blue))
            val file = File(File(root, "project-memory-v1"), fingerprint("A"))
            val before = file.readBytes()
            assertEquals(listOf(red, blue), a.load(1_000_000))
            assertEquals(listOf(blue), a.load(1_000_000).matching("", 1_000_000))
            assertEquals(listOf(red, blue), a.load(200 + 30 * day - 1))
            assertArrayEquals(before, file.readBytes())
        } finally { root.deleteRecursively() }
    }

    @Test fun expiredFactIsRemovedOnceItIsThirtyDaysPastAndAMillisecondMore() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red, blue))
            assertEquals(listOf(blue), a.load(200 + 30 * day + 1))
            assertEquals(listOf(blue), ProjectMemory(root, "A").load(0))
        } finally { root.deleteRecursively() }
    }

    @Test fun expiredFactIsRemovedAtExactlyThirtyDays() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red, blue))
            assertEquals(listOf(blue), a.load(200 + 30 * day))
        } finally { root.deleteRecursively() }
    }

    @Test fun failedRewriteStillReturnsTheFactsAndTheNextSaveWorks() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            val a = ProjectMemory(root, "A")
            a.replace(emptyList(), listOf(red, blue))
            val file = File(File(root, "project-memory-v1"), fingerprint("A"))
            val before = file.readBytes()
            val loaded = a.load(200 + 30 * day + 1) { error("cancelled") }
            assertEquals(listOf(red, blue), loaded)
            assertArrayEquals(before, file.readBytes())
            a.replace(loaded, listOf(blue))
            assertEquals(listOf(blue), a.load(0))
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
            assertEquals(listOf(red), a.load(0))
        } finally { root.deleteRecursively() }
    }
}
