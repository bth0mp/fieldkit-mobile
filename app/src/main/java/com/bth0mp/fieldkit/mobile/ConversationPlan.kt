package com.bth0mp.fieldkit.mobile

internal enum class Recall(val turns: Int, val bytes: Int) {
    Off(0, 0), Brief(2, 1800), Standard(8, 3600), Longer(16, 5600)
}
internal enum class Style(val heat: Double?) { Focused(0.2), Default(null), Creative(0.85) }
internal enum class Length(val tokens: Int?) { Short(128), Medium(384), Default(null) }
internal data class ReplyOptions(
    val memory: Recall = Recall.Standard,
    val style: Style = Style.Default,
    val length: Length = Length.Default,
    val instructions: String = ""
) {
    // Input guard, not a tokenizer. Reserve space for each pair of template markers.
    fun history(turns: List<Turn>, prompt: String): List<Turn> {
        var room = memory.bytes - prompt.toByteArray().size - instructions.toByteArray().size
        var first = turns.size
        while (first > 0 && turns.size - first < memory.turns && room > 0) {
            val turn = turns[first - 1]
            if (turn.question.length > room || turn.answer.length > room) break
            room -= turn.question.toByteArray().size + turn.answer.toByteArray().size + 80
            if (room < 0) break
            first--
        }
        return turns.subList(first, turns.size)
    }
}
