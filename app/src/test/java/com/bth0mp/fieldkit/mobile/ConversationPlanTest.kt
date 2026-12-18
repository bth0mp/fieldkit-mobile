package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ConversationPlanTest {
    private val turns = (1..20).map { Turn("Question $it", "Answer $it", "local") }
    @Test fun remembersSeveralWholeExchangesWithinABudget() {
        val plan = ReplyOptions()
        assertEquals(turns.takeLast(8), plan.history(turns, "New question"))
        assertEquals(turns.takeLast(2), plan.copy(memory = Recall.Brief).history(turns, "Test"))
        assertTrue(plan.copy(memory = Recall.Off).history(turns, "Test").isEmpty())
        assertTrue(plan.history(turns, "a".repeat(5000)).isEmpty())
    }
    @Test fun noFragmentsOrSkippedGapsWhenAnAnswerIsTooBig() {
        val long = Turn("how", "山".repeat(2000), "local")
        assertEquals(turns.takeLast(1), ReplyOptions().history(turns + long + turns.last(), "Why"))
        val normal = Turn("where", "x".repeat(550), "local")
        assertEquals(listOf(normal), ReplyOptions().history(listOf(normal), "Why"))
        assertTrue(ReplyOptions().history(turns + long, "why").isEmpty())
    }
    @Test fun batteryModeAppliesOnlyToTheCurrentRequest() {
        val normal = ReplyOptions(Recall.Longer, Style.Creative, Length.Medium, "Keep units", BatteryMode.Auto)
        assertEquals(normal, normal.forPower(false))
        val lighter = normal.forPower(true)
        assertEquals(normal.copy(memory = Recall.Brief, length = Length.Short), lighter)
        assertEquals(2, lighter.history(turns, "Hello").size)
        assertEquals(128, lighter.length.tokens)
        assertEquals(Length.Medium, normal.forPower(false).length)
        assertEquals(Recall.Off, normal.copy(memory = Recall.Off).forPower(true).memory)
        assertEquals(Recall.Brief, normal.copy(battery = BatteryMode.On).forPower(false).memory)
        assertEquals(Recall.Longer, normal.copy(battery = BatteryMode.Off).forPower(true).memory)
        assertFalse(ReplyOptions().battery.active(true))
    }
}
