package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

// Library search: twelve articles per page for each archive, the ones that say the phrase most often first.
class PhraseRankTest {
    @Test fun matchesAreCountedAsWholeWords() {
        assertEquals(2, articleMatches("Water is wet. Clean water. Waterfall. Seawater.", "water"))
        assertEquals(0, articleMatches("Waterfall", "water"))
        assertEquals(2, articleMatches("iron ore, Iron Ore and iron ores", "iron ore"))
        assertEquals(3, articleMatches("aaa aaa aaa", "aaa"))
        assertEquals(1, articleMatches("50% of 150%", "50%"))
        assertEquals(0, articleMatches("anything", ""))
    }

    private class Fixture(val source: ShelfSource, val bodies: Map<Archive.Article, String>)

    private fun fixture(): Fixture {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val bodies = linkedMapOf<Archive.Article, String>()
        archive.visitBodies({}) { item, body -> bodies[item] = body }
        val tokens = bodies.mapValues { indexWords(it.value).toList() }
        // JVM stand-in for the ordered index postings: article number in archive order.
        return Fixture(ShelfSource("WikiCiv", archive = { archive }, phrase = { _, terms, after ->
            val ordered = tokens.entries.mapIndexedNotNull { index, (item, body) ->
                if (body.windowed(terms.size, transform = { it == terms }).any { it }) index + 1 to item else null
            }
            phrasePage(ordered.filter { it.first > after }.take(PHRASE_BATCH + 1), 0)
        }), bodies)
    }

    @Test fun aPageChecksTwelveArticlesPerArchive() {
        val wiki = fixture()
        assertEquals(12, PHRASE_BATCH)
        // Six articles say "heat source": one page. Ninety say "used for": eight pages, not twenty-three.
        val heat = shelfPage(listOf(wiki.source), "heat source", ShelfCursor())
        assertNull(heat.next)
        assertEquals(6, heat.hits.size)
        var pages = 0
        var cursor = ShelfCursor()
        val seen = mutableListOf<String>()
        while (true) {
            val page = shelfPage(listOf(wiki.source), "used for", cursor)
            pages++
            assertTrue(page.hits.size <= 24)
            seen.addAll(page.hits.map { it.label.substringAfter(" → ") })
            cursor = page.next ?: break
        }
        val expected = wiki.bodies.filter { (item, body) -> item.name.contains("used for", true) || articleOffset(body, "used for") >= 0 }
        assertEquals(expected.keys.map { it.name }.toSet(), seen.toSet())
        assertEquals(seen.distinct(), seen)
        assertEquals((expected.size + 11) / 12, pages)
    }

    @Test fun withinAPageTheArticleThatSaysItMostComesFirst() {
        val wiki = fixture()
        val counts = wiki.bodies.entries.associate { it.key.name to articleMatches(it.value, "water") }
        val page = shelfPage(listOf(wiki.source), "water", ShelfCursor())
        // Title matches are listed first and have no preview. The rest are this page's twelve articles.
        val found = page.hits.filter { it.preview != null }
        assertEquals(12, found.size)
        val order = found.map { counts.getValue(it.label) }
        assertEquals(order.sortedDescending(), order)
        assertTrue("the page is not already in this order", order.first() > order.last())
        for (hit in found) {
            val count = counts.getValue(hit.label)
            assertEquals(hit.label, count > 1, hit.preview!!.startsWith("$count matches · "))
            assertTrue(hit.read().body.contains("water", true))
        }
        // Equal counts keep the archive's order.
        val names = wiki.bodies.keys.map { it.name }
        for ((first, second) in found.zipWithNext()) {
            if (counts.getValue(first.label) == counts.getValue(second.label)) {
                assertTrue(names.indexOf(first.label) < names.indexOf(second.label))
            }
        }
    }
}
