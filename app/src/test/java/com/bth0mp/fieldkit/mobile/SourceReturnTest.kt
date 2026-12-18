package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class SourceReturnTest {
    private fun saved(p: Passage) = Turn("question", "answer", "model", p.title, p.body,
        sourceCount = p.sourceCount, links = decodeLinks(p.links.encodeLinks()))

    @Test fun savedNoteReopensOnlyItsOwnTextEvenWhenTheExcerptStillMatches() {
        val body = "start " + "road ".repeat(400) + "bluebird bridge"
        fun sources(text: String) = localSources(listOf(Note(15, text)), true)
        val turn = saved(retrieve("bluebird", sources(body)).matches.single())
        val citation = turn.citations().single()
        val original = citation.open(sources(body)) as Original.Found
        assertEquals(body, original.body)
        assertEquals(turn.excerpt, body.substring(original.highlight))
        assertEquals(Original.Changed, citation.open(sources("other " + body.drop(6))))
        assertEquals(Original.Unavailable, citation.open(emptyList()))
        assertEquals(Original.Unavailable, citation.open(listOf(ShelfSource("Note 15", text = { body }))))
        assertTrue(turn.excerpt.endsWith("bluebird bridge"))
    }

    @Test fun numberedSourcesKeepExactOffsetsAcrossTwoCutsAndRetry() {
        val docs = (1..3).map { i ->
            ShelfSource("copy$i.txt", text = { "road ".repeat(300) + "bridge $i\n\n[2] fake " + "path ".repeat(300) })
        }
        val matches = retrieve("bridge", docs).matches
        val selected = requireNotNull(chooseSources("bridge", matches, setOf(2, 0, 1)))
        val turn = saved(selected)
        val log = ThreadLog(turns = listOf(turn))
        assertEquals(selected, log.revisit(0).source)
        assertTrue(turn.excerpt.length <= 950)
        assertEquals(3, turn.citations().size)
        turn.citations().forEachIndexed { i, part ->
            val found = part.open(docs.reversed()) as Original.Found
            assertTrue(part.saved.contains("bridge ${i + 1}\n\n[2] fake"))
            assertEquals(part.saved, found.body.substring(found.highlight))
            assertTrue(found.highlight.first > 950)
            assertFalse(log.transcript(true).decodeToString().contains(turn.links[i].key))
            assertFalse(sourcePrompt(selected, "question").contains(turn.links[i].digest))
        }
        assertTrue(turn.copy(excerpt = turn.excerpt.dropLast(1)).citations().isEmpty())
    }

    @Test fun readerAndFindReturnToSecondOccurrenceWithoutSplittingEmoji() {
        val body = "a".repeat(949) + "🔥" + "marker ".repeat(400)
        val source = ShelfSource("read.md", text = { body })
        val document = source.document(source.name, body)
        val pages = body.readerRanges()
        assertEquals(949, pages.first().last + 1)
        val page = pages[2]
        val cut = document.slice("reader", page.first, page.last + 1)
        val match = findGuide(document, "marker").at(250).passage
        for (p in listOf(cut, match, searchShelf(listOf(source), "marker").hits.single().read())) {
            val found = saved(p).citations().single().open(listOf(source)) as Original.Found
            val ranges = body.readerRanges(found.highlight)
            assertEquals(body, ranges.joinToString("") { body.substring(it) })
            assertTrue(ranges.all { it.last - it.first < 950 && !body[it.first].isLowSurrogate() })
            assertTrue(ranges.any { it.first == found.highlight.first && found.highlight.last <= it.last })
            assertEquals(p.body, body.substring(found.highlight))
            if (p == cut) assertEquals(page, found.highlight)
        }
    }

    @Test fun reopensImportedFileAfterReplacementOrLossWithoutChangingChat() {
        val file = File.createTempFile("guide", ".md")
        try {
            file.writeText("Bluebird bridge")
            val turn = saved(retrieve("bridge", listOf(importedText(file))).matches.single())
            val citation = turn.citations().single()
            fun reopen() = citation.open(listOf(importedText(file)))
            assertTrue(reopen() is Original.Found)
            file.writeText("Bluebird bridge closed")
            assertEquals(Original.Changed, reopen())
            file.writeText("x".repeat(1_000_001))
            assertEquals(Original.Unavailable, reopen())
            assertTrue(file.delete())
            assertEquals(Original.Unavailable, reopen())
            assertEquals("Bluebird bridge", turn.excerpt)
        } finally { file.delete() }
    }

    @Test fun realArchiveChecksEditionBodyAndRevokedAccessWithoutUsingDisplayName() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val file = File(sample!!)
        val key = "link:content://example/local"
        val source = ShelfSource("wiki.zim", archive = { Archive(file) }, identity = key)
        val turn = saved(retrieve("abacus", listOf(source)).matches.first())
        assertFalse(turn.links.encodeLinks().contains("content"))
        val citation = turn.citations().single()
        val other = ShelfSource(source.name, archive = { error("wrong book") })
        assertEquals(Original.Unavailable, citation.open(listOf(other)))
        val found = citation.open(listOf(other, source)) as Original.Found
        assertEquals(citation.saved, found.body.substring(found.highlight))
        val link = turn.links.single()
        for (different in listOf(link.copy(edition = "0"), link.copy(digest = "0"))) {
            assertEquals(Original.Changed, Citation(different, turn.excerpt).open(listOf(source)))
        }
        val revoked = ShelfSource(source.name, archive = { throw SecurityException() }, identity = key)
        assertEquals(Original.Unavailable, citation.open(listOf(revoked)))
    }

    @Test fun movedArchiveRequiresExplicitChoiceAndDoesNotRebindHistory() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val file = File(sample!!)
        val before = ShelfSource("old.zim", archive = { Archive(file) })
        val turn = saved(retrieve("abacus", listOf(before)).matches.first())
        val originalLinks = turn.links.encodeLinks()
        val citation = turn.citations().single()
        var opens = 0
        val moved = ShelfSource("new.zim", archive = { opens++; Archive(file) }, identity = "link:new")
        val blocked = ShelfSource("new.zim", archive = { throw SecurityException() })
        val choices = listOf(blocked, moved)
        assertEquals(Original.Unavailable, citation.open(choices))
        assertEquals(Original.Unavailable, citation.tryArchive(blocked))
        assertEquals(0, opens)
        val found = citation.tryArchive(moved) as Original.Found
        assertEquals(1, opens)
        assertEquals(turn.excerpt, found.body.substring(found.highlight))
        assertEquals(Original.Unavailable, citation.open(choices))
        assertEquals(originalLinks, turn.links.encodeLinks())
    }

    @Test fun archiveRetryRejectsWrongEditionBodyPositionAndExcerptAndCanBeCancelled() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val file = File(sample!!)
        val source = ShelfSource("wiki.zim", archive = { Archive(file) })
        val turn = saved(retrieve("abacus", listOf(source)).matches.first())
        val link = turn.links.single()
        val moved = ShelfSource("copy.zim", archive = { Archive(file) })
        for (wrong in listOf(link.copy(edition = "0"), link.copy(digest = "0"), link.copy(start = 1_048_576))) {
            assertEquals(Original.Changed, Citation(wrong, turn.excerpt).tryArchive(moved))
        }
        assertEquals(Original.Changed, Citation(link, "!".repeat(link.length)).tryArchive(moved))
        val citation = turn.citations().single()
        for (stop in 1..3) {
            var checks = 0
            assertThrows(CancellationException::class.java) {
                citation.tryArchive(moved) { if (++checks == stop) throw CancellationException() }
            }
        }
        assertEquals(turn.excerpt, citation.saved)
        assertEquals(citation.open(listOf(source)), citation.tryArchive(moved))
    }

    @Test fun archiveRetryDoesNotReadNotesPdfsOrTextAndHandlesMemoryPressure() {
        val link = SourceLink("a", "b", 0, 4, "c", 0, 1)
        val archive = ShelfSource("copy.zim", archive = { throw AssertionError("unexpected read") })
        val text = ShelfSource("file.md", text = { throw AssertionError("unexpected read") })
        val plain = SourceLink("a", "b", 0, 4)
        for (other in listOf(plain, plain.copy(pdfPage = 1))) {
            assertEquals(Original.Unavailable, Citation(other, "text").tryArchive(archive))
        }
        val citation = Citation(link, "text")
        assertEquals(Original.Unavailable, citation.tryArchive(text))
        assertEquals(Original.Unavailable, citation.tryArchive(ShelfSource("large.zim", archive = { throw OutOfMemoryError() })))
        assertEquals("text", citation.saved)
    }

    @Test fun legacyOrMalformedMetadataKeepsOnlySavedTextAndCancellationPropagates() {
        val doc = ShelfSource("a", text = { "bridge" })
        val turn = saved(retrieve("bridge", listOf(doc)).matches.single())
        val encoded = turn.links.encodeLinks()
        for (bad in listOf("", "../path", encoded.repeat(5), encoded.replace(":0:6:", ":-1:6:"), "$encoded;")) {
            assertTrue(turn.copy(links = decodeLinks(bad)).citations().isEmpty())
        }
        assertTrue(saved(Passage("Saved passage", "bridge")).citations().isEmpty())
        var checks = 0
        assertThrows(CancellationException::class.java) {
            turn.citations().single().open(listOf(doc)) { if (++checks == 2) throw CancellationException() }
        }
        assertEquals("bridge", turn.excerpt)
    }
}
