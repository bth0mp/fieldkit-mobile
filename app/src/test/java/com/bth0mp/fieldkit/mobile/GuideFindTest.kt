package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class GuideFindTest {
    @Test fun jumpsAcrossPageBreaksAndWrapsWithTheSelectedSource() {
        val guide = Passage("a.md", "x".repeat(948) + "É🌲 first" + "🌲".repeat(2000) + "é🌲 second")
        val hits = findGuide(guide, "é🌲")
        assertEquals(2, hits.count)
        val last = hits.at(-1)
        assertTrue(last.passage.body.endsWith("second"))
        assertFalse(last.passage.body.first().isLowSurrogate())
        assertTrue(last.passage.body.length <= 950)
        val first = hits.at(2)
        assertEquals("É🌲", first.passage.body.substring(first.highlight))
        assertTrue(first.passage.body.contains("first"))
        assertFalse(first.passage.body.last().isHighSurrogate())
    }

    @Test fun changedTextAndMissingOrInvalidTermsHaveNoSelection() {
        for (term in listOf("", " ", "absent", "x".repeat(129))) {
            assertEquals(0, findGuide(Passage("a", "x".repeat(200)), term).count)
        }
    }

    @Test fun denseResultsAreBoundedButSparseMatchesReachTheEnd() {
        val guide = Passage("long", "x".repeat(2_000_000) + "end")
        val dense = findGuide(guide, "xx")
        assertEquals(1000, dense.count)
        assertTrue(dense.limited)
        assertTrue(findGuide(guide, "end").at(0).passage.body.endsWith("end"))
    }
}
