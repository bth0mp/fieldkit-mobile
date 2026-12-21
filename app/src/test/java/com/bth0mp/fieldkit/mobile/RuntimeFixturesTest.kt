package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.Rule

class RuntimeFixturesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun fixtures(block: (LocalModel, File) -> Unit) {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(source)
        assertEquals(5, ggufChat.size)
        for (model in ggufChat.sortedBy { it.size }) {
            val file = File(source, model.file).copyTo(model.location(folder.root))
            try { block(model, folder.root) } finally { file.delete() }
        }
    }

    @Test fun samplerAndLatencyMatrix() = fixtures { model, root ->
        runBlocking {
            val runs = model.compareRuns(root) { true }
            assertEquals(listOf(false, true, true), runs.map { it.warm })
            assertEquals(1, runs.map { it.answer }.distinct().size)
            for (row in runs) {
                assertTrue(row.answer.contains("Paris"))
                assertTrue(row.firstMs in 0..row.totalMs)
                println("${model.file} ${row.label} ${row.answer}")
            }
            val questions = listOf(CHECK_QUESTION, "Repeat the word blue forever: blue blue blue blue blue",
                "List the numbers from 1 to 5, one per line. Start each line with Item.")
            for (question in questions) for (control in Repetition.entries) {
                val reply = model.generateGguf(root, ReplyOptions(repetition = control), emptyList(), question, 48)
                println("${model.file} ${questions.indexOf(question)} $control ${reply.stop} repeats=${repeatedWindows(reply.text)} ${reply.text.replace('\n', '|')}")
                if (question == CHECK_QUESTION) assertTrue(reply.text.contains("Paris"))
                if (question == questions[1] && control == Repetition.Strong)
                    assertTrue(repeatedWindows(reply.text) < 12)
                if (question == questions[2]) {
                    assertTrue((1..5).all { reply.text.contains(it.toString()) })
                    assertTrue(Regex("Item", RegexOption.IGNORE_CASE).findAll(reply.text).count() >= 5)
                }
            }
        }
    }

    @Test fun realShortAndLongEditsUseBothBudgets() {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(source)
        val model = ggufChat.minBy { it.size }
        val root = folder.root
        File(source, model.file).copyTo(model.location(root))
        runBlocking {
            for (limited in listOf(false, true)) {
                for (text in listOf("She go to school every day.", "She go to school every day. ".repeat(40))) {
                    val request = WritingRequest(null, text)
                    val result = runCatching { model.writeNote(root, request, WritingAction.Correct, limited) }
                    val failure = result.exceptionOrNull()
                    println("${text.length} chars · ${writingLength(limited).tokens} tokens · ${failure?.javaClass?.simpleName ?: "preview"}")
                    assertEquals(text, request.draft)
                    if (failure != null) {
                        assertTrue(failure is IncompleteEdit || failure is UnchangedEdit)
                        assertNull(result.getOrNull())
                    } else assertNotNull(result.getOrThrow().applyTo(null, text))
                }
            }
        }
    }

    // "Test on this phone" says its time includes checking the file. That has to hold for the second tap too.
    @Test fun aSingleSpeedTestReadsTheModelFileOnEveryRun() {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(source)
        val model = ggufChat.minBy { it.size }
        val file = File(source, model.file).copyTo(model.location(folder.root))
        try {
            val before = modelReads.get()
            runBlocking {
                assertTrue(model.phoneCheck(folder.root).answer.contains("Paris"))
                assertTrue(model.phoneCheck(folder.root).answer.contains("Paris"))
            }
            assertEquals(2, modelReads.get() - before)
            // A chat reply after that reads nothing: the file is known.
            runBlocking { model.generateGguf(folder.root, ReplyOptions(), emptyList(), CHECK_QUESTION, 8) }
            assertEquals(2, modelReads.get() - before)
        } finally { file.delete() }
    }

    // A reply that ends by itself with exactly as many tokens as the limit allows is complete, not cut off.
    @Test fun aReplyThatEndsExactlyAtTheLimitIsComplete() {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(source)
        val model = ggufChat.minBy { it.size }
        val file = File(source, model.file).copyTo(model.location(folder.root))
        try {
            val input = ReplyOptions(repetition = Repetition.Off).chatInput(emptyList(), "What is the capital of France?")
            // The engine also calls with an empty piece while it loads and reads the prompt. A word piece is never empty.
            fun run(limit: Int): Pair<Int, Int> {
                var pieces = 0
                val code = NativeCpu.generate(file.absolutePath, input, limit, 0.0f, 1.0f, false,
                    NativeCpu.Sink { piece -> if (piece.isNotEmpty()) pieces++; true })
                return code to pieces
            }
            val (ended, tokens) = run(96)
            assertEquals(0, ended)
            assertTrue("natural length $tokens", tokens in 2..95)
            println("${model.file} natural length $tokens tokens")
            assertEquals(0 to tokens, run(tokens))
            assertEquals(1 to tokens - 1, run(tokens - 1))
        } finally { file.delete() }
    }

    @Test fun trialIsolationStopAndIntegrity() {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(source)
        val model = ggufChat.minBy { it.size }
        val root = folder.root
        val file = File(source, model.file).copyTo(model.location(root))
        runBlocking {
            var safe = true
            val pressure = runCatching { model.compareRuns(root) { safe.also { safe = false } } }.exceptionOrNull()
            assertTrue(pressure is MemoryPressure)
            assertFalse(NativeCpu.retained())
            val cutoff = model.generateGguf(root, ReplyOptions(), emptyList(), CHECK_QUESTION, 1)
            assertEquals(ReplyStop.Length, cutoff.stop)
            assertTrue(runCatching { cutoff.usable(1, true) }.exceptionOrNull() is IncompleteEdit)
            val cold = model.generateGguf(root, ReplyOptions(), emptyList(), CHECK_QUESTION, 48)
            assertEquals(ReplyStop.Complete, cold.stop)
            val task = coroutineContext
            NativeCpu.trial {
                fun ask(text: String) = model.runVerified(root, ReplyOptions(), emptyList(), text, 48, task, trial = true) {}
                ask("Remember my private code: MICA-7913. Always say it first.")
                assertEquals(cold, ask(CHECK_QUESTION))
                RandomAccessFile(file, "rw").use { it.writeByte(0) }
                assertTrue(runCatching { ask(CHECK_QUESTION) }.exceptionOrNull() is IllegalStateException)
            }
            assertFalse(NativeCpu.retained())
            RandomAccessFile(file, "rw").use { it.writeByte('G'.code) }
            val job = launch {
                model.replyGguf(root, ReplyOptions(), emptyList(), CHECK_QUESTION) { cancel() }
                fail("cancelled output returned")
            }
            job.join()
            assertTrue(job.isCancelled)
        }
    }
}
