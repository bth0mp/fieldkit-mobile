package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

// Ask library has to offer the article that is about the question, and may only make a passage selectable
// when it holds every specific word of the question.
class AskLibraryTest {
    private fun text(name: String, body: String) = ShelfSource(name, text = { body })
    private fun found(question: String, body: String) = retrieve(question, listOf(text("guide.txt", body))).matches.isNotEmpty()

    @Test fun aContractionDoesNotAddAWordToTheQuestion() {
        val water = "Water boils at 100 °C at sea level. That is its boiling point."
        for (question in listOf("What is the boiling point of water?", "What's the boiling point of water?",
            "What’s the boiling point of water?")) assertTrue(question, found(question, water))
        val soap = "Soap is made by mixing fat with lye."
        for (question in listOf("How is soap made?", "How's soap made?", "How’s soap made?", "How'd I make soap?",
            "I'll make soap, how?", "I've lye and fat, how is soap made?")) assertTrue(question, found(question, soap))
        assertEquals(emptyList<String>(), missingQuestionWords("What's the boiling point of water?", listOf(water)))
        assertEquals(listOf("altitude"), missingQuestionWords("What's the altitude?", listOf(water)))
        // "isn't" is still a negated question, which only ever gets suggestions.
        assertTrue(retrieve("Why isn't the water boiling?", listOf(text("guide.txt", water))).matches.isEmpty())
        assertTrue(retrieve("Why can't water boil?", listOf(text("guide.txt", water))).matches.isEmpty())
    }

    @Test fun aGenericVerbIsNotRequiredButASpecificWordIs() {
        val filter = "A water filter removes particles. Layers of sand and charcoal filter the water."
        for (question in listOf("How do I build a water filter?", "How do I make a water filter?",
            "What is the best way to get a water filter?", "How are water filters made?")) assertTrue(question, found(question, filter))
        assertFalse(found("How do I build a water filter on Neptune?", filter))
        assertFalse(found("How do I build a ceramic water filter?", filter))
        // A question made only of generic words still needs them.
        assertFalse(found("How do I make it work?", filter))
        assertTrue(found("How do I make it?", "To make it, mix the two parts."))
    }

    @Test fun howMuchAndHowManyAreNotWordsToLookFor() {
        val stock = "Beef cattle drink 12 to 15 gallons of water a day."
        assertTrue(found("How much water do cattle drink?", stock))
        assertTrue(found("How many gallons do cattle drink a day?", stock))
        assertEquals(listOf("sheep"), missingQuestionWords("How much water do sheep drink?", listOf(stock)))
    }

    @Test fun verbEndingsMatchTheirBaseForm() {
        assertTrue(found("How do I preserve meat?", "Meat is preserved by salting."))
        assertTrue(found("How do I preserve meat?", "Preserving meat needs salt."))
        assertTrue(found("preserved meat", "Salt will preserve meat."))
        assertTrue(found("How do I tan a hide?", "Tanning turns a hide into leather."))
        assertTrue(found("How do I smoke fish?", "Smoked fish keeps for weeks."))
        assertTrue(found("smoking fish", "To smoke fish, hang it over a cool fire."))
        assertTrue(found("How do I purify water?", "Water is purified by boiling."))
        assertTrue(found("dried fruit", "Dry the fruit in the sun."))
        assertTrue(found("stopping bleeding", "Press hard to stop the bleeding."))
        assertTrue(found("How do I bake bread?", "Bread is baked in a clay oven."))
        assertTrue(found("smelt metals", "Steam engines generate power by smelting metals."))
        assertTrue(found("boiling water", "Boil the water for one minute."))
        // Words that only look alike stay apart.
        assertFalse(found("fir tree", "Keep the fire small under a tree."))
        assertFalse(found("plane a board", "Plan the board layout first."))
        assertFalse(found("twine knots", "The twin knots hold."))
        assertFalse(found("string a bow", "Strong bow wood is best."))
    }

    @Test fun theArticleNamedInTheQuestionComesFirst() {
        val named = text("Water filter", "A water filter removes particles from water. Sand and gravel do the work.")
        val incidental = List(4) { i ->
            text("Camp chores $i", "On day $i we build a shelter, carry water and clean the filter before dark.")
        }
        val result = retrieve("How do I build a water filter?", incidental + named)
        assertEquals("Water filter", result.matches.first().title)
        assertEquals(3, result.matches.size)
        assertTrue(result.limited)
    }

    // From the independent review: three incomplete passages that hold more of the question's words
    // must not push the named article out of what is offered.
    @Test fun theNamedArticleIsOfferedEvenWhenThreeOtherIncompletePassagesHoldMoreWords() {
        val named = text("Water", "Water covers most of the planet and falls as rain.")
        val closer = List(4) { i -> text("Camp notes $i", "On day $i we purify water with chlorine tablets before dark.") }
        for (sources in listOf(closer + named, listOf(named) + closer)) {
            val result = retrieve("How do I purify water with iodine tablets?", sources)
            assertTrue(result.matches.isEmpty())
            assertTrue(result.suggestions.map { it.title }.toString(), result.suggestions.any { it.title == "Water" })
            assertEquals(4, result.suggestions.size)
            assertTrue(result.suggestions.all { it.suggestionOnly })
        }
    }

    // The article on the subject of each question, as judged in the review of commit a0ecb60.
    private val subjects = mapOf(
        "How do I make charcoal?" to listOf("Charcoal"),
        "How do I make charcoal from wood?" to listOf("Charcoal"),
        "How can I purify water so it is safe to drink?" to listOf("Water"),
        "How do I purify water?" to listOf("Water"),
        "How do I build a water filter?" to listOf("Water filter"),
        "What is the best way to start a fire without matches?" to listOf("Fire", "Fire striker"),
        "How do I start a fire with a bow drill?" to listOf("Bow drill"),
        "How do you smelt iron ore in a bloomery furnace?" to listOf("Bloomery furnace"),
        "How does a bloomery furnace work?" to listOf("Bloomery furnace"),
        "How does a steam engine work?" to listOf("Steam engine"),
        "How is soap made?" to listOf("Soap"),
        "How do I make soap at home?" to listOf("Soap"),
        "What can I use to treat a wound?" to listOf("Wound Disinfection", "Wound Packing"),
        "How do I disinfect a wound?" to listOf("Wound Disinfection"),
        "How to build a kiln" to listOf("Kiln"),
        "How do I apply a tourniquet?" to listOf("Tourniquet Use"),
        "What is black powder made of?" to listOf("Black powder"),
        "How do I make lye from wood ash?" to listOf("Lye", "Wood ash"),
        "How do you make bricks from clay?" to listOf("Brick"),
        "How can I preserve food without a refrigerator?" to listOf("Food preservation"),
        "How do I preserve meat?" to listOf("Food preservation"),
        "How is glass made?" to listOf("Glass"),
        "How do I make paper?" to listOf("Paper"),
        "How do I make rope from plant fibers?" to listOf("Rope"),
        "What is an abacus used for?" to listOf("Abacus"),
        "How do you perform CPR?" to listOf("Cardiopulmonary Resuscitation"),
        "How do I make vinegar?" to listOf("Vinegar"),
        "How is steel made from iron?" to listOf("Steel"),
        "What plants can be used as medicine?" to listOf("Medicinal Plants"),
        "How do I tan a hide to make leather?" to listOf("Leather"),
        "How do I make a candle?" to listOf("Candle"),
        "How does a pot-in-pot refrigerator keep food cool?" to listOf("Pot-in-pot refrigerator"),
        "How do I make cement?" to listOf("Cement"),
        "What is the boiling point of ethanol?" to listOf("Ethanol"),
        "How do I brew beer?" to listOf("Beer"),
        "How do I make penicillin?" to listOf("Penicillin"),
        "Which mushrooms are poisonous?" to listOf("List of poisonous mushrooms"),
        "How does a compass work?" to listOf("Compass"),
        "How do I make a bow and arrow?" to listOf("Bow and arrow"),
        "How to make quicklime from limestone" to listOf("Quicklime"))

    @Test fun everydayQuestionsReachTheArticleOnTheirSubject() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val postings = mutableListOf<Pair<Archive.Article, Set<String>>>()
        archive.visitBodies({}) { item, body -> postings.add(item to indexWords(body).toSet()) }
        for (titles in subjects.values) for (title in titles) assertTrue(title, postings.any { it.first.name == title })
        // JVM stand-in for ArticleIndex.search: every word required, index order, 12 shown of the first 13.
        val source = ShelfSource("WikiCiv.zim", archive = { archive }, findBodies = { _, terms ->
            val all = postings.filter { it.second.containsAll(terms) }.map { it.first }
            BodyMatches(all.take(12), all.size > 12)
        })
        fun titles(passages: List<Passage>) = passages.map { it.title.substringBefore(" · ") }
        val selectable = mutableListOf<String>()
        val readOnly = mutableListOf<String>()
        val absent = mutableListOf<String>()
        for ((question, wanted) in subjects) {
            val result = retrieve(question, listOf(source))
            // Three slots, plus the article the question names when it would otherwise be left out.
            assertTrue(question, result.matches.size <= 3 && result.matches.size + result.suggestions.size <= 4)
            assertTrue(question, result.suggestions.all { it.suggestionOnly } && result.matches.none { it.suggestionOnly })
            when {
                titles(result.matches).any { it in wanted } -> selectable.add(question)
                titles(result.suggestions).any { it in wanted } -> readOnly.add(question)
                else -> absent.add(question)
            }
            println("${titles(result.matches)} suggestions=${titles(result.suggestions)} <- $question")
        }
        println("subject selectable=${selectable.size} read-only=${readOnly.size} absent=${absent.size}")
        println("read-only: $readOnly")
        // In the review these four questions were not offered their article at all.
        for (question in listOf("How do I build a water filter?", "What is black powder made of?", "How do I make paper?",
            "How do you perform CPR?")) assertTrue(question, question in selectable)
        assertEquals("every question is offered its article", emptyList<String>(), absent)
        // 24 of 40 at a0ecb60. A negated question gets suggestions only, by design.
        assertTrue("selectable for ${selectable.size} of 40", selectable.size >= 33)
        for (question in subjects.keys.filter { it.contains("without") }) assertTrue(question, question in readOnly)
        // A specific word the library does not have still blocks selection.
        assertTrue(retrieve("How do I build a water filter on planet ZX953?", listOf(source)).matches.isEmpty())
        assertTrue(retrieve("What is an abacus made of on planet ZX953?", listOf(source)).matches.isEmpty())
        // In the review, each of these lost every selectable passage when written with a contraction.
        for ((plain, short) in listOf("What is an abacus used for?" to "What's an abacus used for?",
            "How is soap made?" to "How’s soap made?", "What is thermite?" to "What's thermite?",
            "How do I make vinegar?" to "How'd I make vinegar?")) {
            val expected = titles(retrieve(plain, listOf(source)).matches)
            assertTrue(plain, expected.isNotEmpty())
            assertEquals(short, expected, titles(retrieve(short, listOf(source)).matches))
        }
    }
}
