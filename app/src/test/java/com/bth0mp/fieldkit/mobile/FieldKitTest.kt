package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FieldKitTest {
    @get:Rule val folder = TemporaryFolder()
    private val store get() = KitStore(folder.root)
    private val model = ggufChat.first()

    @Test fun privateReferencesFailClosedAndRemovalIsMetadataOnly() {
        val weights = model.location(folder.root).apply { writeText("shared") }
        val file = folder.newFile("manual.txt").apply { writeText("Radio beacon antenna directions") }
        val radio = ShelfSource(file.name, { file.readText() })
        var reads = 0
        val shop = ShelfSource("shop", { reads++; "Workshop lathe calibration" })
        val all = listOf(radio, shop)
        val a = fieldKit("Radio", model, listOf(radio), "antenna")
        val b = fieldKit("Workshop", model, listOf(shop), "lathe")
        store.save(a); store.save(b)
        reads = 0
        val restored = store.list().single { it.name == a.name }
        assertEquals(emptyList<Passage>(), restored.selection.search("lathe calibration", all).matches)
        assertEquals(0, reads)
        assertEquals(a.modelSha, b.modelSha)
        store.remove(a)
        assertEquals(listOf(b), store.list())
        assertEquals("shared", weights.readText())
        assertTrue(file.exists())
        assertThrows(IllegalArgumentException::class.java) {
            fieldKit("Link", model, listOf(ShelfSource("provider", { error("never read") }, identity = "link:1")), "needle")
        }
    }

    @Test fun wikiCivKitChecksLaterPhrasePagesAndRevalidatesTheExactArticle() {
        val sample = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeNotNull(sample)
        val archive = Archive(java.io.File(sample!!))
        val phrase = "heat source"
        val matches = mutableListOf<Archive.Article>()
        archive.visitBodies({}) { item, body -> if (articleOffset(body, phrase) >= 0) matches.add(item) }
        val miss = archive.lookup("Abacus").first { it.name == "Abacus" }
        assertFalse(miss in matches)
        var available = true
        var skipped = 0
        var next: PhrasePage? = PhrasePage(listOf(matches.first()), null, 0)
        val cursors = mutableListOf<Int>()
        val file = ShelfSource("WikiCiv.zim", archive = { check(available); archive }, phrase = { zim, tokens, after ->
            assertSame(archive, zim)
            assertEquals(listOf("heat", "source"), tokens)
            cursors.add(after)
            when (after) {
                0 -> PhrasePage(listOf(miss), 37, skipped)
                37 -> next
                else -> error("unexpected cursor")
            }
        })
        val other = ShelfSource("other.zim", archive = { archive }, phrase = { _, _, _ -> null },
            findBodies = { _, _ -> error("must not fall through to unordered results") })
        val files = listOf(other, file)
        val kit = fieldKit("Heat", model, files, phrase).searchBodies(files)
        val key = file.projectKey
        assertEquals(KitSearch.Found, kit.results.getValue(key).search)
        assertEquals(KitSearch.NeedsIndex, kit.results.getValue(other.projectKey).search)
        assertEquals(listOf(0, 37), cursors)
        store.save(kit)
        val cold = store.list().single()
        val passage = cold.reopen(file)
        assertTrue(passage.body.contains(phrase, true))
        assertEquals(key, passage.links.single().key)
        assertEquals(archive.stamp(), passage.links.single().edition)
        assertTrue(cold.staleSearches(files).isEmpty())
        assertEquals(listOf(0, 37, 0, 37), cursors)
        skipped = 1
        val partial = cold.searchBodies(files)
        assertEquals(KitSearch.FoundLimited, partial.results.getValue(key).search)
        assertEquals(passage, partial.reopen(file))
        assertEquals(setOf(key), cold.staleSearches(files))
        assertTrue(partial.staleSearches(files).isEmpty())
        skipped = 0
        next = PhrasePage(listOf(matches.last()), null, 0)
        assertEquals(setOf(key), cold.staleSearches(files))
        val replaced = cold.searchBodies(files)
        assertNotEquals(passage.links, replaced.reopen(file).links)
        val conversation = KitConversation()
        conversation.bind(cold)
        conversation.passage = passage
        conversation.question = "unsent"
        conversation.bind(replaced)
        assertNull(conversation.passage)
        assertEquals("unsent", conversation.question)
        val wrongEdition = cold.copy(selection = FileSelection(cold.selection.versions + (key to "other")))
        assertEquals(setOf(key), wrongEdition.staleSearches(files))
        assertEquals(KitSearch.Unavailable, wrongEdition.searchBodies(files).results.getValue(key).search)
        assertThrows(IllegalStateException::class.java) { wrongEdition.reopen(file) }
        store.save(partial, cold)
        assertEquals(partial, store.list().single())
        fun expect(status: KitSearch) {
            val result = cold.searchBodies(files).results.getValue(key)
            assertEquals(status, result.search)
            assertNull(result.link)
            assertEquals(setOf(key), cold.staleSearches(files))
        }
        next = null
        expect(KitSearch.NeedsIndex)
        next = PhrasePage(emptyList(), 37, 0)
        expect(KitSearch.IndexError)
        next = PhrasePage(emptyList(), null, 0)
        expect(KitSearch.NoMatch)
        skipped = 1
        expect(KitSearch.Limited)
        fun cancelAfterFirstPage() { if (cursors.lastOrNull() == 0) throw CancellationException() }
        cursors.clear()
        assertThrows(CancellationException::class.java) { cold.searchBodies(files, ::cancelAfterFirstPage) }
        cursors.clear()
        assertThrows(CancellationException::class.java) { cold.staleSearches(files, ::cancelAfterFirstPage) }
        available = false
        expect(KitSearch.Unavailable)
        assertThrows(IllegalStateException::class.java) { cold.reopen(file) }
    }

    @Test fun kitPowerUsesShortOutputAndNeverSilentlyDropsFollowUp() {
        val regular = kitOptions(false)
        val limited = kitOptions(true)
        assertEquals(Length.Short.tokens, regular.ggufLimit)
        assertEquals(regular.ggufLimit, limited.ggufLimit)
        assertEquals(Recall.Brief, limited.memory)
        val source = ShelfSource("guide", { "needle" })
        val kit = fieldKit("Test", model, listOf(source), "needle").searchBodies(listOf(source))
        val passage = kit.reopen(source)
        val prior = Turn("Question", "A".repeat(Recall.Brief.bytes), model.name, excerpt = passage.body, links = passage.links)
        assertEquals(listOf(prior), regular.history(listOf(prior), "Again?"))
        assertTrue(limited.history(listOf(prior), "Again?").isEmpty())
        assertNull(kit.copy(ran = true, followed = true).searchBodies(listOf(source)).ran)
    }

    @Test fun rehearsalDoesNotAskForAnUnsupportedTimeEvenWithoutWeights() {
        val guide = ShelfSource("A", { "The amber marker is at gate 17." })
        val kit = fieldKit("Workshop", model, listOf(guide), "amber").searchBodies(listOf(guide))
        val original = kit.reopen(guide)
        val question = "Where is the amber marker, and when does the gate close?"
        val reason = original.snapshot(question, "").review().stop
        assertNotNull(reason)
        val failure = runCatching {
            kotlinx.coroutines.runBlocking { kit.answer(folder.root, original, null, question) }
        }.exceptionOrNull()
        assertEquals(reason, failure?.message)
        assertNull(kit.ran)
    }

    @Test fun realReplyFollowUpAndRestartWithBodyOnlyZimMatch() {
        val fixture = System.getenv("FIELDKIT_GGUF_FIXTURES")
        val zim = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeTrue(fixture != null && zim != null)
        java.io.File(fixture, model.file).copyTo(model.location(folder.root))
        val sample = java.io.File(zim)
        val article = Archive(sample).lookup("Abacus").first { it.name == "Abacus" }
        var allowed = true
        val archive = ShelfSource("manual.zim", archive = {
            if (!allowed) throw SecurityException()
            Archive(sample)
        }, findBodies = { _, terms ->
            check("arithmetic" in terms)
            BodyMatches(listOf(article), false)
        })
        val notes = ShelfSource("notes", { "An abacus helps with simple arithmetic." })
        val files = listOf(archive, notes)
        val kit = fieldKit("Workshop", model, files, "simple arithmetic").searchBodies(files)
        assertTrue(kit.results.values.all { it.search == KitSearch.Found })
        store.save(kit)
        val passage = kit.reopen(notes)
        val turns = kotlinx.coroutines.runBlocking {
            val first = kit.answer(folder.root, passage, null, "Which tool helps?")
            val second = kit.answer(folder.root, passage, first, "What does it help with?")
            listOf(first, second)
        }
        assertTrue(turns.all { !it.partial && it.answer.isNotBlank() && it.links == passage.links })
        for (invalid in listOf(turns.last().copy(partial = true), turns.last().copy(model = "other"),
                turns.last().copy(answer = "A".repeat(Recall.Brief.bytes)))) {
            assertThrows(IllegalStateException::class.java) {
                kotlinx.coroutines.runBlocking { kit.answer(folder.root, passage, invalid, "Repeat", limited = true) }
            }
        }
        assertThrows(IllegalStateException::class.java) {
            kotlinx.coroutines.runBlocking { kit.answer(folder.root, kit.reopen(archive), turns.last(), "Repeat") }
        }
        val reopened = store.list().single().reopen(archive)
        assertTrue(reopened.body.contains("simple arithmetic"))
        val withoutIndex = ShelfSource(archive.name, archive = archive.archive)
        assertEquals(setOf(archive.projectKey), kit.staleSearches(listOf(withoutIndex, notes)))
        assertEquals(emptySet<String>(), kit.staleSearches(files))
        allowed = false
        assertEquals(listOf("manual.zim"), kit.repairs(files))
        assertEquals(KitSearch.Unavailable, kit.searchBodies(files).results.getValue(archive.projectKey).search)
    }

    @Test fun restartReopensOnlyExactEvidenceWithoutSavingBody() {
        var body = "sensitive detail about antenna matching"
        val source = ShelfSource("A", { body })
        val other = ShelfSource("B", { "another antenna" })
        val miss = ShelfSource("antenna", { "title alone is not enough" })
        val files = listOf(source, other, miss)
        val kit = fieldKit("Radio", model, files, "antenna")
        store.save(kit)
        val checked = kit.searchBodies(files)
        assertEquals(2, checked.results.values.count { it.link != null })
        assertTrue(checked.results.getValue(miss.projectKey).readable)
        store.save(checked, kit)
        val cold = store.list().single()
        assertEquals(body, cold.reopen(source).body)
        val conversation = KitConversation()
        conversation.bind(cold)
        conversation.passage = cold.reopen(source)
        conversation.question = "unsent"
        conversation.bind(store.list().single())
        assertEquals("unsent", conversation.question)
        conversation.bind(cold.copy(name = "Workshop"))
        assertNull(conversation.passage)
        assertTrue(conversation.question.isEmpty())
        assertFalse(folder.root.walk().filter { it.isFile }.any { it.readText().contains("sensitive") })
        body = "changed antenna"
        assertThrows(IllegalStateException::class.java) { cold.reopen(source) }
        assertEquals(listOf("A"), cold.repairs(files))
        assertEquals(listOf("B"), cold.repairs(listOf(ShelfSource("A", { "sensitive detail about antenna matching" }), miss)))
        assertThrows(CancellationException::class.java) { cold.searchBodies(files) { throw CancellationException() } }
        store.remove(cold)
        assertThrows(IllegalStateException::class.java) { store.save(checked, cold) }
    }
}
