package com.bth0mp.fieldkit.mobile

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// Real replies from the pinned GGUF models at the settings a new installation starts with.
// Needs FIELDKIT_GGUF_FIXTURES and the host engine library. Host output, not phone behaviour.
class ReplyLoopFixtureTest {
    @get:Rule val folder = TemporaryFolder()

    // The measure used in the review of commit a0ecb60: at least 40% of the sentences are duplicates,
    // or a run of 72 or more characters occurs three times.
    private fun looping(text: String): Boolean {
        val parts = text.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim().lowercase() }.filter { it.length >= 12 }
        val duplicates = if (parts.isEmpty()) 0 else (100 * (1.0 - parts.toSet().size.toDouble() / parts.size)).toInt()
        val lower = text.lowercase()
        var at = 0
        while (at + 72 <= lower.length) {
            val run = lower.substring(at, at + 72)
            val second = lower.indexOf(run, at + 72)
            if (second >= 0 && lower.indexOf(run, second + 72) >= 0) return true
            at += 7
        }
        return duplicates >= 40
    }

    @Test fun everydayQuestionsRarelyLoopAtTheShippedSettings() {
        val source = System.getenv("FIELDKIT_GGUF_FIXTURES")
        assumeNotNull(source)
        val questions = listOf("How do I purify water?", "List things to pack for a day hike.",
            "What should I do if I get lost in the woods?", "Explain how to start a campfire safely.",
            "Write a checklist for a winter car emergency kit.", "Tell me about knots.", "How do I treat a blister?",
            "Give me tips for staying warm at night while camping.")
        assertEquals(Repetition.Mild, ReplyOptions().repetition)
        var loops = 0
        var stopped = 0
        var cut = 0
        for (model in ggufChat.sortedBy { it.size }) {
            val file = File(source, model.file).copyTo(model.location(folder.root))
            try {
                var here = 0
                for (question in questions) {
                    var shown = ""
                    val reply = runBlocking { model.generateGguf(folder.root, ReplyOptions(), emptyList(), question) { shown = it } }
                    assertTrue(reply.text.isNotBlank())
                    // What is kept after a stop must not itself be a loop by the rules that stopped it.
                    if (reply.stop == ReplyStop.Loop) {
                        stopped++
                        assertNull(question, repeatStart(reply.text + "\n"))
                        assertTrue(shown.trim().startsWith(reply.text))
                        assertTrue("kept text ends with a whole sentence or line: ${reply.text.takeLast(60)}",
                            reply.text.last() in ".!?:)*" || shown.trim()[reply.text.length] == '\n')
                        println("STOPPED ${model.name} \"$question\" kept ${reply.text.length} of ${shown.trim().length} characters\n" +
                            "   kept …${reply.text.takeLast(230).replace('\n', '|')}\n" +
                            "   dropped ${shown.trim().drop(reply.text.length).take(330).replace('\n', '|')}")
                    }
                    if (reply.stop == ReplyStop.Length) cut++
                    if (looping(reply.text)) {
                        here++
                        println("LOOP ${model.name} ${reply.stop} \"$question\" …${reply.text.takeLast(200).replace('\n', '|')}")
                    }
                }
                loops += here
                println("LOOPS ${model.name}: $here of ${questions.size}")
            } finally { file.delete() }
        }
        println("LOOPS total=$loops of ${ggufChat.size * questions.size} stoppedForRepetition=$stopped cutAtLimit=$cut")
        // 18 of 40 with repetition control off and no check on lines and sentences.
        assertTrue("$loops of 40 replies loop", loops <= 6)
    }
}
