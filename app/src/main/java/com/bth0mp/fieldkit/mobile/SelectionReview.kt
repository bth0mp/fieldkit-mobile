package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

// Only accept plain text that can be shown without direction overrides or control codes.
private fun String.reviewable() = canSave(this) && none {
    (it.isISOControl() && it !in "\t\n\r") || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
}

internal class SelectionReview private constructor(val request: WritingRequest, val writable: Boolean) {
    companion object {
        fun open(text: CharSequence?, readOnly: Boolean?, caller: String?): SelectionReview? {
            if (text == null || text.length !in 1..WRITING_LIMIT) return null
            val plain = text.toString()
            if (plain.length != text.length || !plain.reviewable()) return null
            return SelectionReview(WritingRequest(null, plain), readOnly == false && !caller.isNullOrBlank())
        }
    }

    fun result(edit: WritingEdit?): String? {
        if (!writable || edit == null || edit.request !== request) return null
        return edit.replacement.takeIf { it.reviewable() && it == edit.applyTo(null, request.original) }
    }

    fun canPreview(edit: WritingEdit) = edit.request === request && edit.replacement.reviewable()
}

// Main-thread admission. Never start a second chat owner just to handle a selection.
internal class SelectionGate {
    private val checks = mutableStateListOf<() -> Boolean>()
    var running by mutableStateOf(false)
        private set
    val available get() = !running && checks.all { it() }
    fun register(idle: () -> Boolean) { checks.add(idle) }
    fun unregister(idle: () -> Boolean) { checks.remove(idle) }

    suspend fun <T> runExclusive(work: suspend () -> T): T {
        check(available)
        running = true
        try { return work() } finally { running = false }
    }
}

internal val selectionGate = SelectionGate()
