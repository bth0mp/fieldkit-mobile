package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class ArticleIndexTest {
    @Test fun cancellingIndexStillReturnsToTitleSearchOnCallerThread() = runBlocking {
        var state = "Busy"
        val caller = Thread.currentThread()
        val job = launch {
            cancel()
            finishIndex({ "Titles only" }) {
                assertSame(caller, Thread.currentThread())
                state = it
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals("Titles only", state)
    }

    @Test fun validateWholePhrasesEvenWhenPluralFormsShareIndexTokens() {
        val body = "rocks bedrock Rock."
        assertEquals(body.lastIndexOf("Rock"), articleOffset(body, "rock"))
        assertEquals(-1, articleOffset("rocks bedrock", "rock"))
        assertEquals(-1, articleOffset("simple arithmetics", "simple arithmetic"))
        assertEquals(1, articleOffset("(Simple arithmetic)", "simple arithmetic"))
        assertEquals(0, articleOffset("C++ code", "c++"))
    }

    private fun sample(): File {
        val path = System.getenv("ZIM_SAMPLE")
        assumeTrue(path != null)
        return File(path!!)
    }

    @Test fun walkRealBodiesWithBoundedOpenStreamsAndCancel() {
        val file = sample()
        var opens = 0
        val archive = Archive { opens++; file.inputStream() }
        val hits = mutableListOf<String>()
        val report = archive.visitBodies({}) { article, body ->
            if (body.contains("simple arithmetic", true)) hits.add(article.name)
        }
        assertTrue(report.count > 100)
        assertTrue(opens < 10)
        assertTrue("Abacus" in hits)
        assertFalse(archive.lookup("simple arithmetic").isNotEmpty())
        var seen = 0
        assertThrows(CancellationException::class.java) {
            archive.visitBodies({ if (seen == 5) throw CancellationException() }) { _, _ -> seen++ }
        }
        assertEquals(5, seen)
        assertThrows(java.io.IOException::class.java) {
            archive.visitBodies({}) { _, _ -> throw java.io.IOException("disk full") }
        }
    }
    @Test fun askAndLibraryFindBodyOnlyWordsAndRecheckTheArchive() {
        val f = sample()
        val article = Archive(f).lookup("Abacus").first { it.name == "Abacus" }
        var allowed = true
        val source = ShelfSource("WikiCiv.zim", archive = { Archive { if (!allowed) throw SecurityException(); f.inputStream() } },
            findBodies = { _, terms ->
                assertTrue("simple" in terms && "arithmetic" in terms)
                BodyMatches(listOf(article), false)
            })
        val hit = searchShelf(listOf(source), "simple arithmetic").hits.single()
        assertEquals("Abacus", hit.label)
        assertEquals("An Abacus is a tool used for simple arithmetic.", hit.preview)
        assertEquals("Abacus · WikiCiv.zim", hit.read().title)
        assertTrue(hit.read().body.contains("simple arithmetic"))
        val evidence = retrieve("What tool is used for simple arithmetic?", listOf(source))
        assertEquals("Abacus · WikiCiv.zim", evidence.matches.single().title)
        assertTrue(retrieve("simple arithmetic on Neptune", listOf(source)).matches.isEmpty())
        allowed = false
        assertThrows(SecurityException::class.java) { hit.read() }
        assertEquals(1, retrieve("simple arithmetic", listOf(source)).unavailable)
    }
    @Test fun operatorsAreDataAndChangedFilesInvalidateTheIndex() {
        assertEquals(listOf("cross", "or", "rock"), indexWords("Crosses OR \"rocks\"*").toList())
        val file = sample()
        val source = Archive(file)
        assertEquals(source.stamp(), Archive(file).stamp())
        val other = File.createTempFile("replacement", ".zim")
        try {
            file.copyTo(other, overwrite = true)
            java.io.RandomAccessFile(other, "rw").use { it.seek(8); it.write(it.read() xor 255) }
            assertNotEquals(source.stamp(), Archive(other).stamp())
        } finally { other.delete() }
    }
}
