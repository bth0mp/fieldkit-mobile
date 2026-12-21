package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

// Ask library looks at titles for every question. The title words of an archive are read once and kept.
class TitleTermsTest {
    private val limit = TitleTerms.limit
    @Before fun fresh() { TitleTerms.clear() }
    @After fun restore() { TitleTerms.limit = limit; TitleTerms.clear() }

    private fun sample(): File {
        val path = System.getenv("ZIM_SAMPLE")
        assumeTrue(path != null)
        return File(path!!)
    }

    @Test fun theTitleListIsReadOncePerEdition() {
        val file = sample()
        val source = ShelfSource("WikiCiv.zim", archive = { Archive(file) })
        val first = retrieve("water filter", listOf(source))
        assertTrue(first.matches.isNotEmpty())
        assertEquals(1, TitleTerms.reads)
        assertEquals(first.matches.map { it.title }, retrieve("water filter", listOf(source)).matches.map { it.title })
        assertTrue(retrieve("black powder", listOf(source)).matches.isNotEmpty())
        assertEquals("later questions reuse it", 1, TitleTerms.reads)
        assertEquals(1, TitleTerms.editions)
    }

    @Test fun keptTitlesGiveTheSameCandidatesAsReadingTheList() {
        val file = sample()
        val source = ShelfSource("WikiCiv.zim", archive = { Archive(file) })
        val questions = listOf("How do I build a water filter?", "What is black powder made of?", "steam engine",
            "How do I make a bow and arrow?", "Which mushrooms are poisonous?", "pot-in-pot refrigerator", "water",
            "list of", "quantum narwhal")
        fun run() = questions.map { question ->
            val found = retrieve(question, listOf(source))
            Triple(found.matches.map { it.title to it.body }, found.suggestions.map { it.title to it.body }, found.limited)
        }
        val kept = run()
        assertEquals(1, TitleTerms.reads)
        TitleTerms.limit = 0
        TitleTerms.clear()
        assertEquals(kept, run())
        assertEquals("an archive over the limit is not kept", 0, TitleTerms.editions)
        assertEquals(0, TitleTerms.reads)
    }

    // Every question goes through every archive, so one that does not fit must not push another one out.
    @Test fun archivesAreKeptUntilTheBudgetIsFullAndTheRestAreReadEachTime() {
        val file = sample()
        val copies = List(2) { File.createTempFile("edition", ".zim") }
        try {
            copies.forEachIndexed { i, copy ->
                file.copyTo(copy, overwrite = true)
                java.io.RandomAccessFile(copy, "rw").use { it.seek(8L + i); val old = it.read(); it.seek(8L + i); it.write(old xor 255) }
            }
            val all = (listOf(file) + copies).map { edition -> ShelfSource(edition.name, archive = { Archive(edition) }) }
            assertEquals(3, (listOf(file) + copies).map { Archive(it).stamp() }.distinct().size)
            fun titles() = retrieve("water filter", all).let { found -> (found.matches + found.suggestions).map { it.title } }
            val expected = titles()
            assertEquals(3, TitleTerms.editions)
            val one = TitleTerms.words / 3
            assertTrue(one > 300)
            assertEquals(expected, titles())
            assertEquals(3, TitleTerms.reads)

            TitleTerms.clear()
            TitleTerms.limit = one * 2 + one / 2
            repeat(3) { assertEquals(expected, titles()) }
            assertEquals("two fit", 2, TitleTerms.editions)
            assertEquals("the third was tried once, not once per question", 3, TitleTerms.reads)

            TitleTerms.clear()
            TitleTerms.limit = one / 2
            repeat(2) { assertEquals(expected, titles()) }
            assertEquals(0, TitleTerms.editions)
            assertEquals(0, TitleTerms.words)
            assertEquals(3, TitleTerms.reads)
        } finally { copies.forEach { it.delete() } }
    }

    // From the independent review: two questions at once must not both measure their archive against the same free room.
    @Test fun twoArchivesReadAtTheSameTimeStayWithinTheBudget() {
        val file = sample()
        val copy = File.createTempFile("edition", ".zim")
        try {
            file.copyTo(copy, overwrite = true)
            java.io.RandomAccessFile(copy, "rw").use { it.seek(8L); val old = it.read(); it.seek(8L); it.write(old xor 255) }
            val words = setOf("water")
            assertNotNull(TitleTerms.pick(Archive(file), words, words, 4) {})
            val one = TitleTerms.words
            TitleTerms.clear()
            TitleTerms.limit = one + one / 2
            val started = java.util.concurrent.CountDownLatch(1)
            val release = java.util.concurrent.CountDownLatch(1)
            var first: TitleTerms.Picked? = null
            val reader = Thread {
                var held = false
                first = TitleTerms.pick(Archive(file), words, words, 4) {
                    if (!held) { held = true; started.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS) }
                }
            }
            reader.start()
            assertTrue(started.await(10, java.util.concurrent.TimeUnit.SECONDS))
            val second = TitleTerms.pick(Archive(copy), words, words, 4) {}
            release.countDown()
            reader.join(10_000)
            assertNotNull(first)
            assertNull("while one list is being read, another archive is read the plain way", second)
            assertTrue("${TitleTerms.words} words kept of ${TitleTerms.limit}", TitleTerms.words <= TitleTerms.limit)
            // Afterwards the other archive is measured against what is left, and does not fit.
            assertNull(TitleTerms.pick(Archive(copy), words, words, 4) {})
            assertEquals(1, TitleTerms.editions)
            assertNotNull(TitleTerms.pick(Archive(file), words, words, 4) {})
        } finally { copy.delete() }
    }

    @Test fun anEntryCanBeReadAgainByItsPlaceInTheList() {
        val archive = Archive(sample())
        val seen = mutableListOf<Pair<Int, Archive.Article>>()
        archive.scanTitles("", Int.MAX_VALUE, {}) { item, next -> seen.add(next - 1 to item) }
        assertTrue(seen.size > 100 && seen.size <= archive.entryCount)
        val some = listOf(seen.first(), seen[seen.size / 2], seen.last())
        assertEquals(some.map { it.second }, archive.articlesAt(some.map { it.first }))
        assertEquals(emptyList<Archive.Article>(), archive.articlesAt(emptyList()))
        assertThrows(IllegalArgumentException::class.java) { archive.articlesAt(listOf(archive.entryCount)) }
        assertThrows(IllegalArgumentException::class.java) { archive.articlesAt(listOf(-1)) }
    }
}
