package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// Real replies from the pinned GGUF files through the host bridge.
//
// What is compared exactly: the number of prompt tokens a reply had to decode, and replies whose whole
// computation is the same as a fresh one (a first reply, a reply that loads its own copy). A reply that
// builds on kept turns can differ from a fresh one in wording: the earlier output is in memory as it was
// computed, one token at a time, not as it would be read back in blocks, and the rounding differs. Those
// replies are checked for what they must and must not contain.
class KeptReplyFixtureTest {
    @get:Rule val folder = TemporaryFolder()
    private val greedy = ReplyOptions(repetition = Repetition.Off)
    private val paris = "What is the capital of France?"
    private val long = ("To make water safe, first let sediment settle and pour the clear water through a clean cloth. " +
        "Bring it to a rolling boil for at least one minute, or three minutes at high altitude. Let it cool in a covered, " +
        "clean container. If you cannot boil it, use chlorine tablets as directed and wait thirty minutes before drinking. ").repeat(3).trim()

    private fun fixtures(models: List<LocalModel>, block: suspend CoroutineScope.(LocalModel, File) -> Unit) {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        assumeNotNull(source)
        for (model in models) {
            val file = File(source, model.file).copyTo(model.location(folder.root), overwrite = true)
            var passed = false
            try {
                runBlocking { block(model, folder.root) }
                passed = true
            } finally {
                keptReply.release()
                NativeCpu.release()
                // Windows refuses to delete a file that is still mapped, so this also shows the model was let go.
                // Asserted only after a pass, so it cannot hide what the test itself reported.
                val deleted = file.delete()
                if (passed) assertTrue(deleted)
            }
        }
    }
    private val smallest get() = listOf(ggufChat.minBy { it.size })
    private val twoTokenizers get() = smallest + ggufChat.first { it.file.startsWith("qwen2.5-0.5b") }

    private suspend fun LocalModel.ask(root: File, history: List<Turn>, prompt: String, keep: Boolean, limit: Int = 40) =
        generateGguf(root, greedy, history, prompt, limit, keep)

    private fun LocalModel.stamp(root: File) = location(root).keepStamp()

    private fun text(run: (NativeCpu.Sink) -> Int): Pair<Int, String> {
        val out = java.io.ByteArrayOutputStream()
        val code = run(NativeCpu.Sink { piece -> out.write(piece); true })
        return code to out.toString("UTF-8")
    }

    @Test fun theNextReplyDecodesOnlyTheNewTurn() = fixtures(twoTokenizers) { model, root ->
        val questions = listOf(paris, "Name one river that flows through that city.", "Which sea does that river reach?")
        suspend fun chat(): Triple<List<Generated>, List<Int>, List<Turn>> {
            val turns = mutableListOf<Turn>()
            val replies = mutableListOf<Generated>()
            val decoded = mutableListOf<Int>()
            for (question in questions) {
                val reply = model.ask(root, turns, question, keep = true)
                replies += reply
                decoded += NativeCpu.decoded()
                turns += Turn(question, reply.usable(40, false), model.name)
            }
            return Triple(replies, decoded, turns)
        }
        val (kept, keptDecoded, turns) = chat()
        assertTrue(NativeCpu.kept())
        keptReply.release()
        assertFalse(NativeCpu.kept())
        // The same chat again takes the same steps and gives the same replies.
        val (again, againDecoded, _) = chat()
        keptReply.release()
        assertEquals(kept, again)
        assertEquals(keptDecoded, againDecoded)
        // Fresh replies to the same three inputs.
        val fresh = questions.indices.map { model.ask(root, turns.take(it), questions[it], keep = false) to NativeCpu.decoded() }
        val freshDecoded = fresh.map { it.second }
        println("KEPT ${model.file} decoded kept=$keptDecoded fresh=$freshDecoded same wording=${questions.indices.map { kept[it] == fresh[it].first }} " +
            kept.map { it.text.replace('\n', '|') })
        assertEquals(fresh[0].first, kept[0])
        assertEquals(freshDecoded[0], keptDecoded[0])
        assertTrue(kept[0].text.contains("Paris"))
        assertTrue(kept.all { it.text.isNotBlank() })
        // The second reply decodes the end of the first answer and its own question, not the first question again.
        assertTrue(keptDecoded[1] < freshDecoded[1])
        assertTrue(keptDecoded[2] * 2 < freshDecoded[2])
    }

    @Test fun anotherConversationIsNotAffectedByTheOneBefore() = fixtures(twoTokenizers) { model, root ->
        val dog = Turn("My dog is called Biscuit. Remember that.", "I will remember that your dog is called Biscuit.", model.name)
        val cat = Turn("My cat is called Pepper.", "Pepper is a good name for a cat.", model.name)
        val third = "What are my pets called?"
        val both = model.ask(root, listOf(dog, cat), third, keep = true)
        val all = NativeCpu.decoded()
        // A chat that shares only the start, then the earlier chat without its first turn, then the same again.
        val other = model.ask(root, emptyList(), paris, keep = true)
        val shorter = model.ask(root, listOf(cat), third, keep = true)
        val part = NativeCpu.decoded()
        val same = model.ask(root, listOf(cat), third, keep = true)
        assertEquals(1, NativeCpu.decoded())
        println("OTHER ${model.file} decoded all=$all part=$part · ${both.text} · ${other.text} · ${shorter.text} · ${same.text}".replace('\n', '|'))
        assertTrue(part in 2 until all)
        assertTrue(other.text.contains("Paris"))
        assertFalse(other.text.contains("Biscuit") || other.text.contains("Pepper"))
        // The turn about the dog is gone from the input, and with it from the context.
        assertFalse(shorter.text.contains("Biscuit") || same.text.contains("Biscuit"))
    }

    @Test fun aStoppedReplyLeavesTheModelUsable() = fixtures(smallest) { model, root ->
        val job = launch(Dispatchers.Default) {
            model.generateGguf(root, greedy, emptyList(), "Tell me a long story about a lighthouse.", 48, keep = true) { cancel() }
            fail("a cancelled reply was returned")
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(NativeCpu.kept())
        val kept = model.ask(root, emptyList(), paris, keep = true)
        assertTrue(kept.text, kept.text.contains("Paris"))
        assertFalse(kept.text.contains("lighthouse", ignoreCase = true))
    }

    // Stop arrives between two parts of a long history. What was decoded is counted exactly and used again.
    @Test fun aStopWhileTheHistoryIsDecodedKeepsWhatWasDecoded() = fixtures(smallest) { model, root ->
        val path = model.location(root).absolutePath
        val stamp = model.stamp(root)
        val turns = listOf(Turn("How do I treat stream water?", long, model.name), Turn("And lake water?", long, model.name))
        val input = greedy.chatInput(turns, paris)
        // Load the model first, so the sink below is asked only between parts of the history.
        text { NativeCpu.converse(path, stamp, greedy.chatInput(emptyList(), "Hello"), 4, 0f, 1f, it) }
        assertTrue(NativeCpu.kept())
        var calls = 0
        val out = java.io.ByteArrayOutputStream()
        assertEquals(2, NativeCpu.converse(path, stamp, input, 24, 0f, 1f) { piece -> out.write(piece); ++calls < 3 })
        assertEquals(0, out.size())
        val planned = NativeCpu.decoded()
        assertTrue("$planned tokens", planned > 3 * 128)
        val kept = text { NativeCpu.converse(path, stamp, input, 24, 0f, 1f, it) }
        assertEquals(planned - 2 * 128, NativeCpu.decoded())
        assertEquals(0, kept.first)
        assertTrue(kept.second, kept.second.contains("Paris"))
    }

    @Test fun aChangedFileIsLoadedAgain() = fixtures(smallest) { model, root ->
        val path = model.location(root).absolutePath
        val input = greedy.chatInput(emptyList(), paris)
        fun converse(stamp: Long) = NativeCpu.converse(path, stamp, input, 4, 0f, 1f) { true }
        converse(1)
        val all = NativeCpu.decoded()
        assertTrue(all > 8)
        converse(1)
        assertEquals(1, NativeCpu.decoded())
        converse(2)
        assertEquals(all, NativeCpu.decoded())
        assertTrue(NativeCpu.kept())
    }

    // Reading the word list a second time costs about a third of the wait for a short reply, so only a prompt
    // that the three-bytes-per-token estimate doubts is checked before the load. A dense prompt that the
    // estimate passes is still refused, after the load, and a kept model stays usable.
    @Test fun aDensePromptTheEstimatePassesIsRefusedAfterTheLoad() = fixtures(twoTokenizers) { model, root ->
        val path = model.location(root).absolutePath
        val input = "7 3 ".repeat(2900).encodeToByteArray()
        assertTrue((input.size + 2) / 3 + 128 <= 4096)
        var calls = 0
        assertThrows(IllegalArgumentException::class.java) { NativeCpu.generate(path, input, 128, 0f, 1f, false) { calls++; true } }
        assertTrue("the model was not loaded", calls > 0)
        assertThrows(IllegalArgumentException::class.java) { NativeCpu.converse(path, 1, input, 128, 0f, 1f) { true } }
        assertTrue(NativeCpu.kept())
        val reply = text { NativeCpu.converse(path, 1, greedy.chatInput(emptyList(), paris), 24, 0f, 1f, it) }
        assertTrue(reply.second, reply.second.contains("Paris"))
    }

    // The model is asked nothing, and loads nothing, when a long prompt cannot fit.
    @Test fun aPromptThatIsTooLongIsRefusedBeforeTheModelIsLoaded() = fixtures(smallest) { model, root ->
        val path = model.location(root).absolutePath
        val input = " hello".repeat(4300).encodeToByteArray()
        var calls = 0
        val start = System.nanoTime()
        assertThrows(IllegalArgumentException::class.java) { NativeCpu.generate(path, input, 128, 0f, 1f, false) { calls++; true } }
        println("REFUSED ${model.file} in ${(System.nanoTime() - start) / 1_000_000} ms, before loading")
        assertEquals(0, calls)
        assertThrows(IllegalArgumentException::class.java) { NativeCpu.converse(path, 1, input, 128, 0f, 1f) { calls++; true } }
        assertEquals(0, calls)
        assertFalse(NativeCpu.kept())
        // With the model kept, the same refusal leaves it loaded and usable.
        val short = greedy.chatInput(emptyList(), paris)
        NativeCpu.converse(path, 1, short, 4, 0f, 1f) { true }
        calls = 0
        assertThrows(IllegalArgumentException::class.java) { NativeCpu.converse(path, 1, input, 128, 0f, 1f) { calls++; true } }
        assertEquals(0, calls)
        assertTrue(NativeCpu.kept())
        NativeCpu.converse(path, 1, short, 4, 0f, 1f) { true }
        assertEquals(1, NativeCpu.decoded())
    }

    // Two replies at once: the second loads its own copy. A release during a reply takes effect when it ends.
    @Test fun aSecondReplyAtTheSameTimeAndAReleaseDuringAReply() = fixtures(smallest) { model, root ->
        val path = model.location(root).absolutePath
        val input = greedy.chatInput(emptyList(), paris)
        val fresh = text { NativeCpu.generate(path, input, 24, 0f, 1f, false, it) }
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        var first: Pair<Int, String>? = null
        val thread = Thread {
            first = text { sink ->
                NativeCpu.converse(path, 1, input, 24, 0f, 1f) { piece ->
                    if (piece.isNotEmpty() && started.count > 0) { started.countDown(); go.await(60, TimeUnit.SECONDS) }
                    sink.emit(piece)
                }
            }
        }
        thread.start()
        assertTrue(started.await(60, TimeUnit.SECONDS))
        val second = text { NativeCpu.converse(path, 1, input, 24, 0f, 1f, it) }
        assertTrue(NativeCpu.kept())
        NativeCpu.release()
        assertTrue("still in use by the first reply", NativeCpu.kept())
        go.countDown()
        thread.join(60_000)
        // Both started from nothing, so both are computed exactly as a fresh reply is.
        assertEquals(fresh, second)
        assertEquals(fresh, first)
        assertFalse(NativeCpu.kept())
    }

    // Time to the first text of each reply in a growing chat, kept against fresh for the same input.
    // A development computer, not a phone. FIELDKIT_TIMINGS=1 runs the three files of the table in
    // docs/phase-15.md, which takes several minutes.
    @Test fun followUpRepliesStartSooner() {
        val names = if (System.getenv("FIELDKIT_TIMINGS") == null) listOf("SmolLM2-135M")
            else listOf("SmolLM2-360M", "qwen2.5-0.5b", "qwen2.5-1.5b")
        fixtures(ggufChat.filter { model -> names.any { model.file.startsWith(it) } }.sortedBy { it.size }) { model, root ->
            val questions = listOf("How should I treat stream water before drinking it on a hike?",
                "What if I have no way to boil it?", "How long do the tablets need?", "Does cold water change that?",
                "What about cloudy water?")
            class Timed(val firstMs: Long, val decoded: Int, val reply: Generated)
            suspend fun timed(options: ReplyOptions, turns: List<Turn>, question: String, keep: Boolean): Timed {
                val start = System.nanoTime()
                var first = 0L
                val reply = model.generateGguf(root, options, options.history(turns, question), question, 96, keep) {
                    if (first == 0L && it.isNotBlank()) first = System.nanoTime()
                }
                return Timed((first - start) / 1_000_000, NativeCpu.decoded(), reply)
            }
            timed(greedy, emptyList(), paris, keep = false) // reads the file into the system cache
            // Standard memory holds all five short turns. Brief holds two: from the fourth reply on the oldest
            // turn drops out each time, the input no longer starts the same, and all of it is decoded again.
            for (options in listOf(greedy, greedy.copy(memory = Recall.Brief))) {
                val turns = mutableListOf<Turn>()
                val kept = questions.map { question ->
                    timed(options, turns, question, keep = true).also { turns += Turn(question, it.reply.usable(96, false), model.name) }
                }
                keptReply.release()
                val fresh = questions.indices.map { timed(options, turns.take(it), questions[it], keep = false) }
                for (i in questions.indices) println("FOLLOWUP ${model.file} memory=${options.memory} reply ${i + 1}: " +
                    "first text fresh=${fresh[i].firstMs} ms kept=${kept[i].firstMs} ms · decoded fresh=${fresh[i].decoded} kept=${kept[i].decoded}" +
                    " · same wording=${fresh[i].reply == kept[i].reply}")
                assertEquals(fresh[0].reply, kept[0].reply)
                assertEquals(fresh.map { it.decoded }[0], kept[0].decoded)
                assertTrue(kept.all { it.reply.text.isNotBlank() })
                for (i in 1 until questions.size) assertTrue("reply ${i + 1}", kept[i].decoded <= fresh[i].decoded)
                if (options.memory == Recall.Standard) assertTrue(kept.last().decoded * 4 < fresh.last().decoded)
            }
        }
    }
}
