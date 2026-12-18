package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReadyTestTest {
    @Test fun bodyHitRequiresFreshReadAndMatchingDigestEvenOutsideTheExcerpt() {
        val original = "Trail water " + "a".repeat(4000)
        fun probe(second: () -> String): SearchTrial {
            var reads = 0
            val source = ShelfSource("map.md", text = { if (++reads == 1) original else second() })
            return trySearch(listOf(source), " WATER ").also { assertEquals(2, reads) }
        }
        val ok = probe { original } as SearchTrial.Opened
        assertEquals("map.md · from character 1", ok.book)
        assertTrue(ok.sample.contains("water"))
        assertTrue(ok.sample.length <= 950)
        assertEquals(SearchTrial.Changed, probe { original + "!" })
        assertEquals(SearchTrial.CannotOpen, probe { throw SecurityException() })
        assertThrows(CancellationException::class.java) { probe { throw CancellationException() } }
    }

    @Test fun skipsProvidersAndBoundsWorkWithoutReportingAFalseNegative() {
        val link = ShelfSource("online", archive = { error("provider opened") }, identity = "link:provider")
        val guide = ShelfSource("notes.txt", text = { "wind" })
        assertEquals(SearchTrial.Empty, trySearch(listOf(link), "wind"))
        assertEquals(SearchTrial.Unreadable, trySearch(listOf(ShelfSource("bad", text = { error("bad") })), "wind"))
        assertEquals(SearchTrial.NoHit, trySearch(List(5) { guide } + ShelfSource("six", text = { fail(); "rain" }), "rain"))
        for (term in listOf(" ", "x".repeat(65))) assertThrows(IllegalArgumentException::class.java) { trySearch(listOf(guide), term) }
        assertThrows(CancellationException::class.java) { trySearch(listOf(guide), "wind") { throw CancellationException() } }
    }

    @Test fun copiedArchiveSearchReopensArticleWithoutUsingIndex() {
        val sample = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeTrue(sample != null)
        var opens = 0
        val source = ShelfSource("archive", archive = { opens++; Archive(File(sample!!)) }, findBodies = { _, _ -> error("index") })
        val result = trySearch(listOf(source), "abacus") as SearchTrial.Opened
        assertTrue(result.sample.contains("abacus", true))
        assertEquals(2, opens)
    }

    @Test fun onlyFreshEligibleReplyCountsAndCancellationEscapes() {
        val chat = ggufChat.first()
        fun run(model: LocalModel?, fit: Fit, idle: Boolean = true, answer: () -> String = { error("failed") }) = runBlocking {
            tryReply(model, fit, idle) { PhoneResult(1, 2, answer()) }
        }
        val fit = Fit("Likely fits")
        assertEquals(ReplyTrial.Missing, run(null, fit))
        assertEquals(ReplyTrial.Unsupported, run(catalog.first { it.file.endsWith(".litertlm") }, fit))
        assertEquals(ReplyTrial.Memory, run(chat, Fit("Low memory now", false)))
        assertEquals(ReplyTrial.Busy, run(chat, fit, false))
        assertEquals(ReplyTrial.Failed, run(chat, fit))
        assertEquals(ReplyTrial.Failed, run(chat, fit) { " " })
        assertEquals(ReplyTrial.Unsupported, run(chat, fit) { throw UnsatisfiedLinkError() })
        assertThrows(CancellationException::class.java) { run(chat, fit) { throw CancellationException() } }
        assertEquals("Paris", (run(chat, fit) { "Paris" } as ReplyTrial.Output).result.answer)
    }
}
