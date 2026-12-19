package com.bth0mp.fieldkit.mobile

import java.nio.charset.CharacterCodingException

internal fun passageLabel(included: Boolean) = if (included) "Passages only · no generated answer"
    else "Passages omitted · no generated answer"

// Match the UTF-8 reader's limit. Reject rather than silently losing a turn or splitting a code point.
private const val TRANSCRIPT_LIMIT = 1_000_000
internal fun ThreadLog.transcript(withSources: Boolean = false): ByteArray {
    require(!temporary && turns.isNotEmpty())
    val text = StringBuilder()
    fun line(value: String) {
        require(value.length < TRANSCRIPT_LIMIT - text.length && '\u0000' !in value)
        text.appendLine(value)
    }
    line(title.ifBlank { "Saved chat" })
    for ((index, turn) in turns.withIndex()) {
        line("")
        line("Question ${index + 1}")
        line(turn.question)
        line("")
        if (turn.passagesOnly) line(passageLabel(withSources))
        else {
            line("${turn.answerLabel} · ${turn.model}")
            line(turn.answer)
        }
        if (turn.partialSearch) line("Partial search · question or results limited")
        if (withSources && turn.excerpt.isNotEmpty()) {
            line("")
            line("Saved sources")
            line(turn.reference)
            line(turn.excerpt)
        }
    }
    return try {
        text.toString().encodeToByteArray(throwOnInvalidSequence = true).also { require(it.size <= TRANSCRIPT_LIMIT) }
    } catch (e: CharacterCodingException) {
        throw IllegalArgumentException("Invalid text", e)
    }
}
