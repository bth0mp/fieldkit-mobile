package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.util.concurrent.CancellationException

class IndexResumeTest {
    @Test fun restartAtCommittedDirectoryOffsetWithoutDuplicates() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val file = File(sample!!)
        val full = mutableListOf<Archive.Article>()
        val expected = Archive(file).visitBodies({}) { article, _ -> full.add(article) }
        val seen = mutableListOf<Archive.Article>()
        var saved = Archive.Coverage(0, 0)
        assertThrows(CancellationException::class.java) {
            Archive(file).visitBodies({ if (seen.size == 137) throw CancellationException() },
                checkpoint = { saved = it }) { article, _ -> seen.add(article) }
        }
        assertEquals(137, saved.count)
        val result = Archive(file).visitBodies({}, resume = saved) { article, _ -> seen.add(article) }
        assertEquals(full, seen)
        assertEquals(expected, result)
    }

    @Test fun rejectInconsistentCheckpointBeforeReadingAnyMoreArticles() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        for (bad in listOf(Archive.Coverage(9, 2, 10), Archive.Coverage(-1, 1, 3),
                Archive.Coverage(0, 0, Int.MAX_VALUE), Archive.Coverage(Int.MAX_VALUE, 1, 10))) {
            assertThrows(IllegalArgumentException::class.java) {
                archive.visitBodies({}, resume = bad) { _, _ -> fail("Read through invalid checkpoint") }
            }
        }
    }
}
