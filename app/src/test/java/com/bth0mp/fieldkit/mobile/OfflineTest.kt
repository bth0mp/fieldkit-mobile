package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class OfflineTest {
    private val small = Capacity(2_000_000_000L, 960_000_000L, 480_000_000L, false)
    private val large = Capacity(12_000_000_000L, 6_000_000_000L, 30_000_000_000L, false)
    @Test fun recommendWithinBudget() {
        assertEquals("SmolLM2 135M", small.recommended()?.name)
        assertNull(small.copy(low = true).recommended())
        assertNull(small.copy(disk = 200_000_000L).recommended())
        assertTrue(large.recommended()!!.size > 2_000_000_000L)
        assertTrue(catalog.size >= 8)
        assertEquals(catalog.size, catalog.distinctBy { it.sha }.size)
        assertTrue(catalog.all { (it.isGgufChat() || safeModelPath(it.repo, it.file)) && it.advice() != "Community file • features may vary" })
    }
    @Test fun firstRunOffersTheRecommendedModelFirst() {
        val pick = large.recommended()!!
        assertEquals(pick, firstChoices(pick).first())
        assertEquals(catalog.toSet(), firstChoices(pick).toSet())
        assertEquals(catalog.size, firstChoices(pick).size)
        assertEquals(catalog.sortedBy { it.size }, firstChoices(null))
    }
    @Test fun queueReservesSpaceAndSkipsExistingFiles() {
        val two = catalog.take(2)
        val bytes = two.sumOf { it.size }
        assertEquals(two, large.plan(two + two, emptySet()).files)
        assertEquals(listOf(two.last()), large.plan(two, setOf(two.first().sha)).files)
        assertFalse(large.copy(disk = bytes + 100_000_000L).plan(two, emptySet()).ready)
        assertFalse(small.plan(listOf(pictureModel), emptySet()).ready)
        assertFalse(large.plan(two, two.map { it.sha }.toSet()).ready)
        assertTrue(large.plan(catalog + pictureModel, emptySet()).ready)
    }

    @Test fun selectAllAvoidsTightMemoryAndReservesSharedSpace() {
        assertEquals(catalog.take(2), small.bundle(emptySet()))
        assertTrue(small.bundle(catalog.take(2).map { it.sha }.toSet()).isEmpty())
        val phone = large.copy(disk = 700_000_000)
        assertTrue(phone.plan(phone.bundle(emptySet()), emptySet()).ready)
        assertEquals(catalog.toSet(), large.bundle(emptySet()).toSet())
        assertTrue(catalog.all { it.sha.matches(Regex("[0-9a-f]{64}")) && it.revision.length == 40 })
    }

    @Test fun makeDefaultSelectionVisibleAndRoundUpDownloads() {
        val pick = large.recommended()!!
        assertEquals(pick, setupOptions(pick, emptySet()).first())
        assertFalse(pick in setupOptions(pick, setOf(pick.sha)))
        assertEquals("106 MB", catalog.first().label)
        assertEquals("2660 MB", pick.label)
    }

    @Test fun compactQwenStillNeedsWorkingMemory() {
        val qwen = catalog.filter { it.repo == "litert-community/Qwen3-0.6B" }
        assertEquals(2, qwen.size)
        val limited = Capacity(4_000_000_000L, 1_800_000_000L, 8_000_000_000L, false)
        assertTrue(qwen.none { it in limited.bundle(emptySet()) })
        assertEquals("Qwen2 0.5B", limited.recommended()?.name)
        assertEquals("SmolLM2 360M", limited.copy(available = 1_200_000_000L).recommended()?.name)
    }
}
