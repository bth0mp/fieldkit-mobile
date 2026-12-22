package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

// People ask "how deep", and guides say "depth".
class SameSenseTest {
    private fun found(question: String, body: String): Boolean {
        val whole = retrieve(question, listOf(ShelfSource("t", text = { body }))).matches.isNotEmpty()
        val paged = retrieve(question, listOf(ShelfSource("t", pages = { accept, each -> if (accept(body)) each(Passage("t", body)) }))).matches.isNotEmpty()
        assertEquals("a page is never passed over by mistake", whole, paged)
        return whole
    }

    @Test fun anEverydayWordFindsTheWordTheGuideUses() {
        assertTrue(found("How deep should a farm pond be?", "The depth of a farm pond depends on the climate."))
        assertTrue(found("How wide is the spillway?", "Table 2 gives the width of each spillway."))
        assertTrue(found("How thick is the clay blanket?", "The thickness of the clay blanket is given below."))
        assertTrue(found("How do I stop severe bleeding?", "Stop a severe hemorrhage with firm pressure."))
        assertTrue(found("How much water does a cow need?", "Cattle need more water in summer."))
        assertTrue(found("What is the depth of a pond?", "A pond is deep enough at eight feet."))
        assertTrue(found("mould on aluminium", "Clean mold from aluminum."))
    }

    @Test fun aWordFoundThisWayIsNotReportedAsMissing() {
        assertEquals(emptyList<String>(), missingQuestionWords("How deep is a farm pond?", listOf("The depth of a farm pond.")))
        assertEquals(listOf("wide"), missingQuestionWords("How wide is a farm pond?", listOf("The depth of a farm pond.")))
    }

    @Test fun everyPairWorksInBothDirections() {
        val groups = listOf("deep deeper depth", "wide wider width", "thick thicker thickness", "bleed bleeding hemorrhage haemorrhage",
            "cow cows cattle", "color colors colour colours", "mold molds mould", "fiber fibers fibre", "aluminum aluminium", "gasoline petrol")
        for (group in groups) for (asked in group.split(' ')) for (written in group.split(' ')) {
            assertTrue("$asked finds $written", found("$asked of the panel", "The panel and its $written."))
            assertEquals("$asked, $written", emptyList<String>(), missingQuestionWords(asked, listOf(written)))
        }
    }

    @Test fun relatedWordsAreNotTheSameWord() {
        assertFalse(found("How deep is the pond?", "The width of the pond."))
        assertFalse(found("How do I treat a horse?", "How to treat cattle."))
        assertFalse(found("How long do I boil water?", "The length of a water pipe. Boil it."))
    }

    @Test fun checksOfAnAnswerStayLiteral() {
        assertFalse(sameWording("The farm pond depth varies widely.", "The farm pond is deep and varies widely."))
    }
}
