package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

class PassageSearchTest {
    @Test fun wikiCivReferenceQueries() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val bodies = linkedMapOf<Archive.Article, String>()
        archive.visitBodies({}) { item, body -> bodies[item] = body }
        val tokens = bodies.mapValues { indexWords(it.value).toList() }
        val postings = tokens.mapValues { it.value.toSet() }
        var ordered = emptyList<Pair<Int, Archive.Article>>()
        var previous = emptyList<String>()
        val source = ShelfSource("WikiCiv", archive = { archive }, phrase = { _, terms, after ->
            // JVM stand-in for ordered FTS4 postings; verify each candidate against real ZIM bytes.
            if (terms != previous) {
                ordered = tokens.entries.mapIndexedNotNull { index, (item, body) ->
                    if (body.windowed(terms.size, transform = { it == terms }).any { it }) index + 1 to item else null
                }
                previous = terms
            }
            phrasePage(ordered.filter { it.first > after }.take(PHRASE_BATCH + 1), 0)
        }, findBodies = { _, terms ->
            val candidates = postings.filterValues { it.containsAll(terms) }.keys.toList()
            BodyMatches(candidates.take(12), candidates.size > 12)
        })
        val phrases = listOf("heat source", "materials used", "water filter", "drinking water", "clean water", "boil water",
            "start fire", "steam engine", "simple arithmetic", "crop rotation", "water wheel", "made from", "used for",
            "iron ore", "wood ash", "high temperature")
        val questions = listOf("What is an abacus used for?", "How do I make charcoal from wood?",
            "How can I purify water so it is safe to drink?", "How do I purify water?",
            "What is the best way to start a fire without matches?", "How do you smelt iron ore in a bloomery furnace?",
            "How does a bloomery furnace work?", "How does a steam engine work?", "How is soap made?",
            "How do I make soap at home?", "What can I use to treat a wound?", "How to build a kiln", "steam engine")
        var misses = 0
        var wrong = 0
        val start = System.nanoTime()
        for (q in phrases) {
            val expected = bodies.filter { (item, body) -> item.name.contains(q, true) || articleOffset(body, q) >= 0 }.keys.map { it.name }.toSet()
            val actual = mutableListOf<String>()
            var cursor = ShelfCursor()
            do {
                val page = shelfPage(listOf(source), q, cursor)
                assertTrue(page.gaps.isEmpty() && page.unavailable.isEmpty())
                actual.addAll(page.hits.map { it.label.substringAfter(" → ") })
                val next = page.next ?: break
                assertTrue(page.limited && next.after > cursor.after)
                cursor = next
            } while (true)
            if (q == "heat source") assertEquals(6, actual.size)
            if (q == "used for") assertTrue("more than one page", cursor.after > 0)
            misses += (expected - actual.toSet()).size
            wrong += (actual - expected).size
            println("$q ${actual.size}/${expected.size} extra=${actual - expected} ${if (q == phrases.first()) actual else ""}")
            assertEquals(actual.distinct(), actual)
        }
        println("phrases ${(System.nanoTime()-start)/1000000} ms misses=$misses wrong=$wrong")
        val then = System.nanoTime()
        val ranks = questions.map { q ->
            val result = retrieve(q, listOf(source))
            val titles = result.matches.map { it.title.substringBefore(" ·") }
            println("$q $titles limited=${result.limited} suggestions=${result.suggestions.map { it.title.substringBefore(" ·") }}")
            if (q == questions[2] || q == questions[9]) {
                val topic = if (q == questions[2]) "Water" else "Soap"
                assertTrue((result.matches + result.suggestions).any { it.title.startsWith("$topic ·") })
            }
            titles
        }
        println("questions ${(System.nanoTime()-then)/1000000} ms")
        val air = bodies.entries.single { it.key.name == "Air" }.value
        val split = air.indexOf("suitable", ignoreCase = true)
        assertTrue(split >= 0 && split / 950 != (split + 7) / 950)
        val match = findInText(Passage("Air", air), "suitable").at(0)
        assertEquals("suitable", match.passage.body.substring(match.highlight).lowercase())
        val pages = air.readerRanges()
        println("Air suitable visible=${pages.any { air.substring(it).contains("suitable", true) }}")
        assertEquals(0, misses + wrong)
        assertTrue("Steam engine" in ranks[7] && "Steam engine" in ranks.last())
        assertTrue("Bloomery furnace" in ranks[6])
        assertFalse("A wall material is not a furnace explanation", "Clay" in ranks[6])
        assertTrue("Bloomery furnace" in ranks[5] || "Iron" in ranks[5])
        assertTrue(ranks[4].isEmpty())
        assertTrue(pages.any { air.substring(it).contains("suitable", true) })
    }

    @Test fun emptyCandidatePageIsPartialAndBoundToEdition() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val unrelated = archive.lookup("Abacus").first { it.name == "Abacus" }
        val source = ShelfSource("review", archive = { archive }, phrase = { _, _, after ->
            assertEquals(0, after)
            PhrasePage(listOf(unrelated), 10, 1)
        })
        val result = searchShelf(listOf(source), "heat source")
        assertTrue(result.hits.isEmpty() && result.limited && result.gaps.single().contains("review"))
        val stale = shelfPage(listOf(source), "heat source", result.next!!.copy(edition = "other"))
        assertTrue(stale.limited && stale.unavailable == listOf("review"))
        val unsupported = searchShelf(listOf(source), "x".repeat(129))
        assertTrue(unsupported.limited && unsupported.gaps.isNotEmpty())
        val unindexed = searchShelf(listOf(ShelfSource("bare", archive = { archive })), "heat source")
        assertTrue(unindexed.limited && unindexed.gaps.single().contains("bare"))
    }

    @Test fun boundsAndRepeatedTokens() {
        assertEquals("\"go or go\"", phraseExpression(indexWords("Go OR go").toList()))
        val files = List(70) { i -> ShelfSource("$i", text = { if (i == 69) "final target" else "" }) }
        val first = searchShelf(files, "target")
        assertTrue(first.hits.isEmpty() && first.limited)
        val second = shelfPage(files, "target", first.next!!)
        assertEquals("69", shelfPage(files, "target", second.next!!).hits.single().book)
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            shelfPage(files, "target", first.next) { throw java.util.concurrent.CancellationException() }
        }
        val state = ShelfPages()
        val position = state.restore("target", files)
        position.forward(first.next)
        assertEquals(first.next, state.restore("target", files).cursor)
        assertEquals(ShelfCursor(), state.restore("target", files.reversed()).cursor)
    }

    @Test fun oldSpanAndLongWord() {
        val body = "abc ".repeat(236) + "suitable 🔥" + "x".repeat(2200) + " tail"
        val file = ShelfSource("guide", text = { body })
        val doc = file.document(file.name, body)
        val saved = doc.slice("old page", 950, 1900)
        val original = Citation(decodeLinks(saved.links.encodeLinks()).single(), saved.body).open(listOf(file)) as Original.Found
        assertEquals(saved.body, original.body.substring(original.highlight))
        assertTrue(body.readerRanges(original.highlight).any { it.first == 950 && it.last >= 1899 })
        val ranges = body.readerRanges()
        assertEquals(body, ranges.joinToString("") { body.substring(it) })
        assertTrue(ranges.all { it.last - it.first < 950 && !body[it.first].isLowSurrogate() })
        assertTrue(body.substring(ranges.first()).endsWith(" "))
        val match = findInText(doc, "suitable 🔥").at(0)
        assertEquals("suitable 🔥", match.passage.body.substring(match.highlight))
        val link = match.passage.links.single()
        assertEquals(body.indexOf("suitable"), link.start + match.highlight.first)
        assertEquals(match.passage.body, body.substring(link.start, link.start + link.length))
        val long = "x".repeat(945) + " tail"
        val across = findInText(doc, long).at(0)
        assertEquals(long, across.passage.body.substring(across.highlight))
    }

    @Test fun referenceListsAreNotEvidence() {
        val refs = ShelfSource("list", text = { "Camp inventory\nReferences\nsteam engine" })
        val reversed = ShelfSource("reverse", text = { "engine steam" })
        val straight = ShelfSource("direct", text = { "steam engine" })
        val found = retrieve("steam engine", listOf(refs, reversed, straight))
        assertEquals(listOf("direct", "reverse"), found.matches.map { it.title })
        assertEquals("list", found.suggestions.single().title)
    }

    @Test fun questionsRespectIdentityAndNegation() {
        val selected = ShelfSource("same", text = { "Steam engines generate power by smelting metals." }, identity = "selected")
        val other = ShelfSource("same", text = { error("outside project") }, identity = "other")
        val files = FileSelection(mapOf(selected.projectKey to fingerprint(selected.text!!())))
        fun ask(q: String) = files.search(q, listOf(other, selected))
        assertTrue(ask("How do steam engines work?").matches.single().let(files::allows))
        assertTrue(ask("smelt metals").matches.isNotEmpty())
        assertTrue(ask("steam engines without power").matches.isEmpty())
        assertTrue(ask("not steam engines").suggestions.single().let(files::allows))
        assertTrue(ask("steam engines on Neptune").suggestions.single().let(files::allows))
        assertTrue(ask("steam engines on Neptune").matches.isEmpty())
        assertTrue(ask("quantum narwhal").matches.isEmpty())
    }
}
