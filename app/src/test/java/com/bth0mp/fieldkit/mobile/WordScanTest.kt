package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.Random
import org.junit.Assert.*
import org.junit.Test

// Retrieval reads every word of every page, so it scans text by hand. The regular expression is the definition.
class WordScanTest {
    private val pattern = Regex("[\\p{L}\\p{N}]+")
    private fun scanned(text: String) = buildList { forEachWord(text) { from, to -> add(text.substring(from, to)) } }

    @Test fun findsTheSameWordsAsThePattern() {
        val samples = listOf("", " ", "a", "Water boils at 100 °C.", "don’t stop-it_now", "日本語 water", "naïve Ünï²½Ⅷ x",
            "\ud801\udc00\ud801\udc28 deseret", "\ud83d\udd25fire\ud83d\udd25", "broken \ud83d", "\udc00low", "e\u0301 mark", "١٢٣ ٣", "end9")
        for (text in samples) assertEquals(text, pattern.findAll(text).map { it.value }.toList(), scanned(text))
        val random = Random(7)
        val letters = "aZ9 .,-’\n_²½Ⅷé日\ud83d\udd25\ud801\udc00\u0301"
        repeat(3000) {
            val text = String(CharArray(random.nextInt(24)) { letters[random.nextInt(letters.length)] })
            assertEquals(text, pattern.findAll(text).map { it.value }.toList(), scanned(text))
        }
    }

    // The words asked about, so a test can see which text holds them.
    private fun holds(question: String, body: String) =
        retrieve(question, listOf(ShelfSource("t", pages = { accept, each -> if (accept(body)) each(Passage("t", body)) }))).matches.isNotEmpty()

    @Test fun aWordSplitAtTheEndOfALineIsStillThatWord() {
        for (end in listOf("\n", "\r\n", " \n", "\n  ", "\n\t", "\t\n")) {
            assertTrue(holds("impervious blanket", "Lay a blan-${end}ket of impervious clay."))
            assertTrue("Both halves of a compound", holds("drop inlet spillway", "Use a drop-${end}inlet spillway."))
        }
        assertTrue("a half and the whole", holds("drop dropinlet", "A drop-\ninlet pipe."))
        assertFalse("a hyphen inside a line joins nothing", holds("blanket clay", "A blan-ket of clay."))
        assertFalse("a dash between words joins nothing", holds("fishpond", "They fish -\npond life."))
        assertTrue(holds("spillway design", "The spill-\nway needs a de-\nsign."))
        assertEquals("nothing missing", emptyList<String>(), missingQuestionWords("blanket", listOf("a blan-\r\nket")))
    }

    @Test fun skippingAPageNeverHidesAMatch() {
        val words = ("dry dried drying dries smoke smoked smoking stop stopped stopping cookie cookies match matches box boxes " +
            "glass glasses preserve preservation ash ashes water filter pump tan tanned tie tied leaf shred string deep deeper depth cow cows cattle bleeding hemorrhage colour color x 9 ÉTÉ été")
            .split(' ')
        val random = Random(11)
        repeat(4000) {
            fun pick(n: Int) = List(n) { words[random.nextInt(words.size)] }.joinToString(" ")
            val question = pick(1 + random.nextInt(4))
            val body = pick(1 + random.nextInt(6)).let { if (random.nextBoolean()) it.uppercase() else it }
            val whole = retrieve(question, listOf(ShelfSource("t", text = { body })))
            val paged = retrieve(question, listOf(ShelfSource("t", pages = { accept, each -> if (accept(body)) each(Passage("t", body)) })))
            assertEquals("$question | $body", whole.matches.map { it.body } to whole.suggestions.map { it.body },
                paged.matches.map { it.body } to paged.suggestions.map { it.body })
        }
    }
}
