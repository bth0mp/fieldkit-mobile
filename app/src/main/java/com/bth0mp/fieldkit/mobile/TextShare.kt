package com.bth0mp.fieldkit.mobile

// Source identity stays in memory. Only the reviewed string crosses the Android boundary.
internal class TextShare private constructor(val text: String, private val source: Source) {
    private sealed interface Source
    private data class Answer(val thread: String, val index: Int) : Source
    private data class Saved(val note: Note) : Source
    private data class Selection(val note: Note?, val draft: String, val start: Int, val end: Int) : Source

    fun open(current: TextShare?, chooser: (String) -> Unit): Boolean {
        if (current == null || current.source != source || current.text != text) return false
        return try {
            chooser(text)
            true // Request launched, not proof of delivery.
        } catch (_: RuntimeException) {
            false
        }
    }

    companion object {
        fun answer(thread: String, index: Int, turn: Turn) = preview(turn.labeledAnswer, Answer(thread, index))

        fun saved(note: Note) = preview(note.text, Saved(note))

        fun selection(note: Note?, draft: String, anchor: Int, cursor: Int): TextShare? {
            val start = minOf(anchor, cursor)
            val end = maxOf(anchor, cursor)
            if (start < 0 || end > draft.length || start == end || !canSave(draft)) return null
            return preview(draft.substring(start, end), Selection(note, draft, start, end))
        }

        private fun preview(text: String, source: Source): TextShare? {
            if (!canSave(text) || text.any {
                    (it.isISOControl() && it !in "\t\n\r") || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
                }) return null
            return TextShare(text, source)
        }
    }
}
