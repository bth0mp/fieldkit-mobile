package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RuntimePolicyTest {
    @Test fun writingAndChatAgreeForBothSaverStates() = runBlocking {
        for (mode in BatteryMode.entries) for (saver in listOf(false, true)) {
            val policy = WritingPolicy(mode, saver)
            val expected = if (mode == BatteryMode.On || mode == BatteryMode.Auto && saver) 128 else 384
            assertEquals(expected, policy.limit)
            assertEquals(expected, ReplyOptions(battery = mode).forPower(saver).ggufLimit)
            for (text in listOf("She walk.", "She walk. ".repeat(115))) {
                val request = WritingRequest(null, text)
                val failure = runCatching {
                    request.suggest(WritingAction.Correct, policy.limited) { settings, _ ->
                        assertEquals(expected, settings.ggufLimit)
                        text
                    }
                }.exceptionOrNull()
                assertTrue(failure is UnchangedEdit)
                assertEquals(text, request.draft)
            }
        }
    }

    @Test fun inputPreviewIncludesEscapedTemplateAndHistory() {
        val settings = ReplyOptions(instructions = "Use units")
        val history = listOf(Turn("one", "two", "test"))
        val plan = ReplyPlan(settings, "<|hello 日本語", history, 100, 384)
        val budget = plan.budget(true)
        assertEquals(chatMl(settings.instructions, history, plan.prompt).size, budget.bytes)
        assertEquals(3712, budget.maxInput)
        assertTrue(budget.label.contains("estimate", ignoreCase = true))
        assertNull(plan.budget(false).maxInput)
        assertEquals(Repetition.Mild, settings.repetition)
    }

    @Test fun loopGuardIgnoresListsAndOrdinaryRepeats() {
        assertNull(wordLoopStart("blue ".repeat(11)))
        assertNotNull(wordLoopStart("Blue " + "blue ".repeat(11)))
        assertNull(wordLoopStart("blue\n".repeat(16)))
        assertNull(wordLoopStart("- blue ".repeat(16)))
        assertNull(wordLoopStart((1..24).joinToString("\n") { "Item $it" }))
        assertNull(wordLoopStart("0 ".repeat(20)))
        assertNull(wordLoopStart("ha ".repeat(11) + "haha"))
    }

    @Test fun incompleteOutputAndFailuresNeverMasqueradeAsUnchanged() {
        val reasons = listOf(UnchangedEdit(), IncompleteEdit(128), IncompleteEdit(128, repeated = true), NotShorter(),
            IllegalStateException(), PowerChanged())
        assertEquals(6, reasons.map(::writingFailure).distinct().size)
        for (reply in listOf(Generated("partial", ReplyStop.Length), Generated("bad\uFFFD", ReplyStop.Complete),
            Generated("blue", ReplyStop.Loop))) {
            val failure = runCatching { reply.usable(128, true) }.exceptionOrNull()
            assertTrue(failure is IncompleteEdit)
            // A reply stopped for repeating itself did not run out of room: do not blame the token budget.
            assertEquals(reply.stop == ReplyStop.Loop, (failure as IncompleteEdit).repeated)
        }
        assertTrue(writingFailure(IncompleteEdit(128)).contains("128 token"))
        assertFalse(writingFailure(IncompleteEdit(128, repeated = true)).contains("token"))
        assertTrue(writingFailure(IncompleteEdit(128, repeated = true)).contains("repeat"))
        assertEquals("partial", Generated("partial", ReplyStop.Length).usable(128, false))
    }

    @Test fun lowMemoryNeverRetainsWeights() {
        val model = ggufChat.first()
        val ok = Capacity(8_000_000_000, 6_000_000_000, 0, false)
        assertTrue(ok.canCompare(model))
        assertFalse(ok.copy(low = true).canCompare(model))
        assertFalse(ok.copy(available = model.memoryBudget() - 1).canCompare(model))
    }
}
