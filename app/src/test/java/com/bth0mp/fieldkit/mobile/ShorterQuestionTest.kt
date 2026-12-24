package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

// A question that names one thing the guide does not say is a miss. The sheet can then offer the words the closest
// passage does hold, but only when that search really finds something, and never for a question asked with "not".
class ShorterQuestionTest {
    private val beacon = "The Nerafjord beacon flashes violet at noon. The Nerafjord beacon uses 47 lanterns."
    private fun closest(question: String, body: String) =
        retrieve(question, listOf(ShelfSource("guide.txt", text = { body }))).also { assertTrue(it.matches.isEmpty()) }.suggestions.firstOrNull()

    @Test fun neverTurnsOnePointFiveGallonsIntoFive() {
        val question = "Do cattle drink 1.5 gallons?"
        val suggestion = requireNotNull(closest(question, "Cattle drink 5 gallons."))
        assertTrue(suggestion.suggestionOnly)
        assertNull(shorterQuestion(question, suggestion))
    }

    @Test fun neverDropsAnAbsentQuantity() {
        val question = "Do cattle drink 20 gallons?"
        val suggestion = requireNotNull(closest(question, "Cattle drink 5 gallons."))
        assertNull(shorterQuestion(question, suggestion))
    }

    @Test fun neverReassemblesAQuantityEvenWhenOnlyAnotherWordIsMissing() {
        for (amount in listOf("1.5", "1,5", "1/2", "1–5", "-5", "5:5", "½", "٥", "５", "𝟝", "5L")) {
            val question = "Dairy cattle: water intake $amount?"
            val body = "Cattle: water intake $amount."
            val page = ShelfSource("guide.pdf", pages = { accept, each ->
                if (accept(body)) each(Passage("guide.pdf", body))
            })
            for (source in listOf(ShelfSource("guide.txt", text = { body }), page)) {
                val result = retrieve(question, listOf(source))
                assertTrue(question, result.matches.isEmpty())
                val suggestion = result.suggestions.single()
                assertEquals(question, listOf("dairy"), missingQuestionWords(question, listOf(suggestion.body)))
                assertNull(question, shorterQuestion(question, suggestion))
            }
        }
    }

    @Test fun neverDropsAQuantityOrLimitWrittenInWords() {
        for (constraint in listOf("one gallon", "FIVE gallons", "twenty gallons", "half a gallon", "double that",
            "only water", "under capacity", "over capacity", "the minimum", "the maximum")) {
            val question = "Do cattle drink $constraint?"
            val suggestion = requireNotNull(closest(question, "Cattle drink water. A gallon measures capacity in gallons."))
            assertNull(question, shorterQuestion(question, suggestion))
        }
    }

    @Test fun aNumberInTheGuideAloneDoesNotBlockAnOrdinarySearch() {
        val question = "How deep should a farm pond be?"
        val suggestion = requireNotNull(closest(question, "Pond depth is 5 feet."))
        assertEquals(listOf("farm"), missingQuestionWords(question, listOf(suggestion.body)))
        assertEquals("deep pond", shorterQuestion(question, suggestion))
    }

    @Test fun offersTheWordsThatThePassageHolds() {
        val question = "What color is the Nerafjord beacon?"
        val shorter = shorterQuestion(question, closest(question, beacon))
        assertEquals("nerafjord beacon", shorter)
        val found = retrieve(shorter!!, listOf(ShelfSource("guide.txt", text = { beacon })))
        val picked = found.select(shorter, question, setOf(0))!!
        assertTrue("the shorter search stays marked as partial", picked.partialSearch)
        assertEquals(listOf("color"), picked.snapshot(question, "").review().missing)
    }

    @Test fun offersNothingWhenItWouldNotHelp() {
        assertNull(shorterQuestion("What color is the Nerafjord beacon?", null))
        // Two missing words may be what the question is about.
        val cow = "Stock ponds supply water. Animals drink more in summer."
        assertNull(shorterQuestion("Where does a brown cow drink water?", Passage("guide.txt", cow, suggestionOnly = true)))
        // One word left says too little about what was asked.
        val beaconOnly = "What color is a beacon?"
        assertNull(shorterQuestion(beaconOnly, Passage("guide.txt", beacon, suggestionOnly = true)))
        // Dropping words from a negated question would turn it round.
        val negated = "Why does the Nerafjord beacon not flash green?"
        assertNull(shorterQuestion(negated, closest(negated, beacon)))
        // Every word is there already: something else made the match weak.
        assertNull(shorterQuestion("Nerafjord beacon", Passage("guide.txt", beacon, suggestionOnly = true)))
        // The words are there, but so far apart that the shorter search would miss too.
        val apart = "Nerafjord is a village. " + "Snow falls there. ".repeat(20) + "A beacon stands by the road."
        assertNull(shorterQuestion("What color is the Nerafjord beacon?", Passage("guide.txt", apart, suggestionOnly = true)))
    }
}
