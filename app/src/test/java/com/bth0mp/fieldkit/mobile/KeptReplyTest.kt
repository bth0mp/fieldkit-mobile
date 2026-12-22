package com.bth0mp.fieldkit.mobile

import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class KeptReplyTest {
    private fun waitFor(count: AtomicInteger, value: Int) {
        val end = System.nanoTime() + 5_000_000_000L
        while (count.get() < value && System.nanoTime() < end) Thread.sleep(5)
    }

    @Test fun nothingIsReleasedBeforeAnythingWasUsed() {
        val freed = AtomicInteger()
        IdleRelease(20) { freed.incrementAndGet() }.release()
        Thread.sleep(80)
        assertEquals(0, freed.get())
    }

    @Test fun aRequestReleasesAtOnceAndOnlyOnce() {
        val freed = AtomicInteger()
        val kept = IdleRelease(60_000) { freed.incrementAndGet() }
        kept.begin()
        kept.end()
        kept.release()
        assertEquals(1, freed.get())
        kept.release()
        assertEquals(1, freed.get())
    }

    @Test fun whatIsNotUsedAgainIsReleasedAfterTheIdleTime() {
        val freed = AtomicInteger()
        val kept = IdleRelease(40) { freed.incrementAndGet() }
        kept.begin()
        kept.end()
        assertEquals(0, freed.get())
        waitFor(freed, 1)
        Thread.sleep(120)
        assertEquals(1, freed.get())
    }

    // A slow reply can take longer than the idle time. The clock starts when it ends.
    @Test fun theClockDoesNotRunDuringAUse() {
        val freed = AtomicInteger()
        val kept = IdleRelease(40) { freed.incrementAndGet() }
        kept.begin()
        kept.end()
        kept.begin()
        Thread.sleep(200)
        assertEquals(0, freed.get())
        kept.end()
        waitFor(freed, 1)
        assertEquals(1, freed.get())
    }

    @Test fun aUseAfterAReleaseIsHeldAgain() {
        val freed = AtomicInteger()
        val kept = IdleRelease(40) { freed.incrementAndGet() }
        kept.begin()
        kept.end()
        kept.release()
        kept.begin()
        kept.end()
        waitFor(freed, 2)
        assertEquals(2, freed.get())
    }

    // A release that arrives during a use reaches the owner, which lets go when the use ends.
    @Test fun aRequestDuringAUseIsPassedOn() {
        val freed = AtomicInteger()
        val kept = IdleRelease(60_000) { freed.incrementAndGet() }
        kept.begin()
        kept.release()
        assertEquals(1, freed.get())
        kept.end()
        assertEquals(2, freed.get())
        kept.release()
        assertEquals(2, freed.get())
    }

    // The request can arrive after the use began but before the model was loaded.
    @Test fun aModelLoadedAfterTheRequestIsLetGoWhenTheUseEnds() {
        var loaded = false
        val kept = IdleRelease(60_000) { loaded = false }
        kept.begin()
        kept.release()
        loaded = true
        kept.end()
        assertFalse(loaded)
    }

    @Test fun aModelStaysLoadedOnlyWhenMemoryIsNotShort() {
        val model = ggufChat.minBy { it.size }
        val budget = model.memoryBudget()
        fun phone(available: Long, low: Boolean = false, total: Long = 8_000_000_000) = Capacity(total, available, 9_000_000_000, low)
        fun Capacity.keeps(holding: Boolean) = keepsReply(wanted = true, temporary = false, model) { holding }
        assertTrue(phone(budget).keeps(holding = false))
        assertFalse(phone(budget - 1).keeps(holding = false))
        // What is already loaded has been paid for. It stays unless Android reports low memory.
        assertTrue(phone(budget - 1).keeps(holding = true))
        assertFalse(phone(budget * 2, low = true).keeps(holding = true))
        assertFalse(phone(budget * 2, total = 0).keeps(holding = false))
        assertFalse(phone(0).keeps(holding = false))
    }

    // "Already loaded" holds for the model that is loaded. After a switch, the new model passes the room check again.
    @Test fun whatIsLoadedCountsOnlyForItsOwnModelFile() {
        val folder = java.nio.file.Files.createTempDirectory("kept").toFile()
        try {
            val first = java.io.File(folder, "a.gguf").apply { writeText("a") }
            val other = java.io.File(folder, "b.gguf").apply { writeText("b") }
            val kept = KeptModel()
            assertFalse(kept.holds(first, loaded = true))
            kept.started(first)
            assertTrue(kept.holds(first, loaded = true))
            assertFalse(kept.holds(other, loaded = true))
            assertFalse(kept.holds(first, loaded = false))
            // The same path with other content is another model.
            first.writeText("changed")
            assertFalse(kept.holds(first, loaded = true))
            kept.started(first)
            kept.released()
            assertFalse(kept.holds(first, loaded = true))

            val model = ggufChat.minBy { it.size }
            val tight = Capacity(8_000_000_000, model.memoryBudget() - 1, 9_000_000_000, false)
            kept.started(first)
            assertTrue(tight.keepsReply(wanted = true, temporary = false, model) { kept.holds(first, loaded = true) })
            assertFalse(tight.keepsReply(wanted = true, temporary = false, model) { kept.holds(other, loaded = true) })
        } finally { folder.deleteRecursively() }
    }

    @Test fun keepingIsAReplySettingThatStartsOffAndBatteryLimitsLeaveItAlone() {
        assertFalse(ReplyOptions().keepLoaded)
        assertTrue(ReplyOptions(keepLoaded = true, battery = BatteryMode.On).forPower(false).keepLoaded)
        // Writing help builds its own settings and never keeps a model.
        var seen: ReplyOptions? = null
        kotlinx.coroutines.runBlocking {
            WritingRequest(null, "She go.").suggest(WritingAction.Correct, false) { settings, _ -> seen = settings; "She goes." }
        }
        assertFalse(checkNotNull(seen).keepLoaded)
    }

    // A speed test or a photo question that cannot start for a reason that has nothing to do with memory (the
    // file is gone, the model is not a GGUF chat model) leaves the kept model loaded.
    @Test fun aRefusalThatDoesNotNeedTheMemoryLeavesTheKeptModelLoaded() {
        val steps = mutableListOf<String>()
        assertThrows(IllegalStateException::class.java) {
            releaseKeptFor(ready = false, release = { steps += "release" }) { steps += "fit"; true }
        }
        assertEquals(emptyList<String>(), steps)
    }

    // The fit is judged with the kept model out of memory, so a refusal for memory comes after the release.
    @Test fun theFitIsJudgedAfterTheKeptModelIsReleased() {
        val steps = mutableListOf<String>()
        releaseKeptFor(ready = true, release = { steps += "release" }) { steps += "fit"; true }
        assertEquals(listOf("release", "fit"), steps)
        steps.clear()
        assertThrows(IllegalStateException::class.java) {
            releaseKeptFor(ready = true, release = { steps += "release" }) { steps += "fit"; false }
        }
        assertEquals(listOf("release", "fit"), steps)
    }

    // Off unless the user turned it on, and never for a temporary chat. In both cases the engine is not even asked.
    @Test fun nothingStaysLoadedUnlessAskedForAndNeverForATemporaryChat() {
        val model = ggufChat.minBy { it.size }
        val phone = Capacity(8_000_000_000, 1, 9_000_000_000, false)
        val asked = { fail("the engine was asked"); true }
        assertFalse(phone.keepsReply(wanted = false, temporary = false, model, asked))
        assertFalse(phone.keepsReply(wanted = true, temporary = true, model, asked))
        assertTrue(phone.keepsReply(wanted = true, temporary = false, model) { true })
    }
}
