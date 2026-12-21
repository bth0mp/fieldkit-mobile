package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.RandomAccessFile
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// The same rules as TitleTermsTest, on archives built here, so they are checked without the large fixture.
class TitleTermsSmallArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val limit = TitleTerms.limit
    @Before fun fresh() { TitleTerms.clear() }
    @After fun restore() { TitleTerms.limit = limit; TitleTerms.clear() }

    private val titles = listOf("Black powder", "Steam engine", "Water filter", "Water wheel", "Wind pump")

    // One archive per edition number: the same titles, another identifier in the header.
    private fun archive(edition: Int, names: List<String> = titles): Archive {
        val text = names.map { "About $it.".toByteArray() }
        val file = ZimTestFiles.write(folder.newFile("edition-$edition.zim"),
            clusters = listOf(ZimTestFiles.Cluster(1, ZimTestFiles.blobs(*text.toTypedArray()))),
            items = names.mapIndexed { i, name -> ZimTestFiles.Item(name, 0, i) })
        RandomAccessFile(file, "rw").use { it.seek(8); it.write(edition) }
        return Archive(file)
    }

    private fun words(vararg word: String) = word.toSet()

    @Test fun theBestTitlesComeBackInOrderAndTheListIsReadOnce() {
        val archive = archive(1)
        val picked = checkNotNull(TitleTerms.pick(archive, words("water", "filter"), words("water", "filter"), 3) {})
        // "Water filter" has both words, "Water wheel" one. Places are positions in the title list.
        assertEquals(listOf(titles.indexOf("Water filter"), titles.indexOf("Water wheel")), picked.entries)
        assertFalse(picked.more)
        assertEquals(1, TitleTerms.reads)
        assertEquals(1, TitleTerms.editions)
        assertEquals(10, TitleTerms.words)
        val again = checkNotNull(TitleTerms.pick(archive, words("steam"), words("steam"), 3) {})
        assertEquals(listOf(titles.indexOf("Steam engine")), again.entries)
        assertEquals("a later question reuses the kept words", 1, TitleTerms.reads)
        assertTrue(checkNotNull(TitleTerms.pick(archive, words("narwhal"), words("narwhal"), 3) {}).entries.isEmpty())
    }

    @Test fun moreMatchesThanAskedForAreReported() {
        val picked = checkNotNull(TitleTerms.pick(archive(1), words("water", "wind", "steam"), words("water", "wind", "steam"), 2) {})
        assertEquals(2, picked.entries.size)
        assertTrue(picked.more)
    }

    @Test fun anArchiveOverTheBudgetIsNotKeptAndIsTriedOnlyOnce() {
        TitleTerms.limit = 9
        val archive = archive(1)
        assertNull(TitleTerms.pick(archive, words("water"), words("water"), 3) {})
        assertNull(TitleTerms.pick(archive, words("water"), words("water"), 3) {})
        assertEquals(0, TitleTerms.editions)
        assertEquals(0, TitleTerms.words)
        assertEquals("the list is not read again for every question", 1, TitleTerms.reads)
        TitleTerms.limit = 0
        TitleTerms.clear()
        assertNull(TitleTerms.pick(archive, words("water"), words("water"), 3) {})
        assertEquals("with no budget the list is never read to keep it", 0, TitleTerms.reads)
    }

    // Every question goes through every archive, so one that does not fit never pushes another one out.
    @Test fun theSecondArchiveIsKeptOnlyWhileTheBudgetHasRoom() {
        TitleTerms.limit = 15
        val first = archive(1)
        val second = archive(2)
        assertNotEquals(first.stamp(), second.stamp())
        assertNotNull(TitleTerms.pick(first, words("water"), words("water"), 3) {})
        assertNull(TitleTerms.pick(second, words("water"), words("water"), 3) {})
        assertEquals(1, TitleTerms.editions)
        assertEquals(10, TitleTerms.words)
        assertNotNull(TitleTerms.pick(first, words("wheel"), words("wheel"), 3) {})
        assertEquals(2, TitleTerms.reads)

        TitleTerms.clear()
        TitleTerms.limit = 20
        assertNotNull(TitleTerms.pick(first, words("water"), words("water"), 3) {})
        assertNotNull(TitleTerms.pick(second, words("water"), words("water"), 3) {})
        assertEquals(2, TitleTerms.editions)
        assertEquals(20, TitleTerms.words)
    }
}
