package com.bth0mp.fieldkit.mobile

internal enum class Recall(val turns: Int, val bytes: Int) {
    Off(0, 0), Brief(2, 1800), Standard(8, 3600), Longer(16, 5600)
}
internal enum class Style(val heat: Double?) { Focused(0.2), Default(null), Creative(0.85) }
internal enum class Length(val tokens: Int?) { Short(128), Medium(384), Default(null) }
internal enum class BatteryMode {
    Off, Auto, On;
    fun active(saver: Boolean) = this == On || (this == Auto && saver)
}
internal data class ReplyOptions(
    val memory: Recall = Recall.Standard,
    val style: Style = Style.Default,
    val length: Length = Length.Default,
    val instructions: String = "",
    val battery: BatteryMode = BatteryMode.Off,
    // GGUF chat only. With Off, about half of the replies of the small models repeated themselves.
    val repetition: Repetition = Repetition.Mild,
    // Per-turn only. Temporary chat must not add even the fallback ChatML system role.
    val omitSystem: Boolean = false,
    // GGUF chat only. The model and its context stay loaded after a reply (see keptReply). Off at first:
    // docs/phase-15.md asks for a memory check on a phone before a model stays loaded.
    val keepLoaded: Boolean = false,
    // On: Send opens Next reply whenever there is something to choose (docs/phase-18.md). Off: Send sends
    // with the usual choice. Read by Send only; it changes nothing in the reply itself.
    val reviewEach: Boolean = true
) {
    fun forPower(saver: Boolean) = if (!battery.active(saver)) this else copy(
        memory = if (memory == Recall.Off) Recall.Off else Recall.Brief,
        length = Length.Short
    )

    val ggufLimit get() = length.tokens ?: 384
    fun inputCost(prompt: String) = prompt.toByteArray().size + instructions.toByteArray().size

    // Input guard, not a tokenizer. Reserve space for each pair of template markers.
    fun history(turns: List<Turn>, prompt: String): List<Turn> {
        var room = memory.bytes - inputCost(prompt)
        var first = turns.size
        while (first > 0 && turns.size - first < memory.turns && room > 0) {
            val turn = turns[first - 1]
            if (turn.partial || turn.passagesOnly || turn.question.length > room || turn.answer.length > room) break
            room -= turn.recallCost()
            if (room < 0) break
            first--
        }
        return turns.subList(first, turns.size)
    }
}

internal fun Turn.recallCost() = question.toByteArray().size + answer.toByteArray().size + 80