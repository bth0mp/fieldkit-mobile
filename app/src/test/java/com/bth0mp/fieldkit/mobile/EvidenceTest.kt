package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class EvidenceTest {
    @Test fun findAndRankAnExactExcerptWithoutTheUserChoosingAFile() {
        val body = "padding ".repeat(118) + "Bluebird trail crosses Cedar Creek." + " after".repeat(200)
        val files = listOf(ShelfSource("wrong.txt", text = { "Bluebird trail is nearby" }),
            ShelfSource("trip.md", text = { body }), ShelfSource("missing.zim", archive = { throw SecurityException() }))
        val result = retrieve("Where does Bluebird trail cross Cedar Creek?", files)
        val hit = result.matches.single()
        assertTrue(hit.title.startsWith("trip.md"))
        assertTrue(hit.body.length <= 950 && hit.body.contains("Bluebird trail crosses Cedar Creek."))
        assertTrue(body.contains(hit.body))
        assertEquals(1, result.unavailable)
        assertTrue(retrieve("Where is Bluebird trail in Peru?", files).matches.isEmpty())
        assertTrue(retrieve("What is it?", files).matches.isEmpty())
        assertThrows(CancellationException::class.java) { retrieve("trail", files) { throw CancellationException() } }
    }
    @Test fun matchesRealArchiveWithoutInventingMissingSupport() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val sources = listOf(ShelfSource("WikiCiv.zim", archive = { Archive(File(sample!!)) }))
        val hit = retrieve("What is an abacus used for?", sources).matches.first()
        assertEquals("Abacus · WikiCiv.zim", hit.title)
        assertTrue(hit.body.contains("abacus", true))
        assertTrue(retrieve("What is an abacus made of on planet ZX953?", sources).matches.isEmpty())
    }
    @Test fun searchesImportedGuidesButNotesOnlyWhenRequested() {
        val notes = listOf(Note(7, "Bluebird uses locker 345."))
        val basic = localSources(notes, false) + listOf(
            ShelfSource("Camping", text = { "Pitch my tent here." }),
            ShelfSource("Power outage", text = { "Power outage procedures." }))
        assertTrue(retrieve("Bluebird locker", basic).matches.isEmpty())
        assertEquals("Note 7", retrieve("Bluebird locker", localSources(notes, true)).matches.single().title)
        assertEquals("Camping", retrieve("Where should I pitch my tent?", basic).matches.first().title)
        assertEquals("Power outage", retrieve("What should I do in a power outage?", basic).matches.first().title)
        assertTrue(retrieve("Where can I pitch my tent in Atlantis?", basic).matches.isEmpty())
    }
    @Test fun compactEvidenceWinsAndMissingTermsDoNotLeakAcrossPassages() {
        val docs = listOf("snow " + "and ".repeat(400) + "ice", "snow and ice", "snow ice", "snow or ice", "snow with ice")
            .mapIndexed { index, body -> ShelfSource("$index.txt", text = { body }) }
        val result = retrieve("snow and ice", docs)
        assertTrue(result.limited)
        assertEquals(3, result.matches.size)
        assertEquals("2.txt", result.matches.first().title)
        assertFalse(result.matches.any { it.title.startsWith("0.txt") })
    }
}
