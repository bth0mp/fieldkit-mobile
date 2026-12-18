package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class ShelfScopeTest {
    @Test fun selectedFilesOnlyForNamesBodiesAndRetry() {
        var otherReads = 0
        val a = ShelfSource("camp.txt", text = { "Camp North" })
        val b = ShelfSource("camp.md", text = { "Camp South" })
        val other = ShelfSource("camp.zim", archive = { otherReads++; error("not selected") })
        val files = listOf(other, a, b)
        val scope = ShelfScope(files, setOf(a.identity, b.identity))
        assertFalse(scope.includeNotes)
        assertFalse(scope.shows(other.identity, "camp"))
        assertTrue(scope.shows(other.identity, "")) // management remains available
        val hits = searchShelf(scope.sources, "camp").hits
        assertEquals(listOf(a, b), hits.map { it.source })
        val retry = ShelfScope(files, setOf(hits.last().source.identity))
        assertEquals("Camp South", searchShelf(retry.sources, "camp").hits.single().read().body)
        assertEquals(0, otherReads)
        val all = ShelfScope(files, null)
        assertTrue(all.includeNotes)
        assertEquals(files, all.sources)
    }

    @Test fun missingAmbiguousAndEmptyNeverBroaden() {
        val a = ShelfSource("camp.txt", text = { "camp" })
        val b = ShelfSource("camp.md", text = { "camp" })
        for (scope in listOf(ShelfScope(listOf(a), setOf(a.identity, b.identity)),
            ShelfScope(listOf(a, a, b), setOf(a.identity)), ShelfScope(listOf(a), emptySet()))) {
            assertTrue(scope.blocked)
            assertTrue(scope.sources.isEmpty())
            assertFalse(scope.shows(a.identity, "camp"))
            assertFalse(scope.includeNotes)
        }
    }

    @Test fun failureCancellationAndLength() {
        val file = ShelfSource("trail.md", text = { throw SecurityException() })
        val selected = ShelfScope(listOf(file), setOf(file.identity)).sources
        assertEquals(listOf(file.name), searchShelf(selected, "river").unavailable)
        assertThrows(CancellationException::class.java) { searchShelf(selected, "river") { throw CancellationException() } }
        assertThrows(IllegalArgumentException::class.java) { searchShelf(selected, "x".repeat(951)) }
    }

    @Test fun sameNamedArchivesCanBeSearchedIndividually() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val file = File(sample!!)
        var copied = 0
        val a = ShelfSource("map.zim", archive = { copied++; Archive(file) })
        val b = ShelfSource("map.zim", archive = { Archive(file) }, identity = "link:private")
        val files = listOf(a, b)
        val hits = searchShelf(files, "Abacus").hits.filter { it.label == "Abacus" }
        assertEquals(listOf(a, b), hits.map { it.source })
        assertNotEquals(a.shelfLabel, b.shelfLabel)
        assertFalse(b.shelfLabel.contains("private"))
        val scope = ShelfScope(files, setOf(hits.last().source.identity))
        val match = searchShelf(scope.sources, "Abacus").hits.single { it.label == "Abacus" }
        assertEquals(b.projectKey, match.read().links.single().key)
        assertEquals(1, copied)
    }
}
