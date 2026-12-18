package com.bth0mp.fieldkit.mobile

const val MAX_LENGTH = 8000

fun canSave(text: String) = text.length <= MAX_LENGTH && text.isNotBlank() &&
    '\u0000' !in text && Charsets.UTF_8.newEncoder().canEncode(text)

internal fun Note.revise(body: String?, commit: (Long, Long, String) -> Boolean): Note? {
    if (body == null || body == text || !canSave(body)) return null
    if (!commit(id, revision, body)) return null
    return copy(text = body, revision = revision + 1)
}

internal fun Note.togglePin(commit: (Note) -> Boolean): Note? =
    if (commit(this)) copy(pinned = !pinned) else null

internal fun noteResults(notes: List<Note>, query: String, pinnedOnly: Boolean): List<Pair<Note, Int?>> {
    val term = query.trim()
    return notes.mapNotNull { note ->
        if (pinnedOnly && !note.pinned) return@mapNotNull null
        val line = matchingLine(note.text, term)
        if (line == null && term.isNotEmpty()) null else note to line
    }.sortedByDescending { it.first.pinned }
}

fun matchingLine(text: String, query: String): Int? {
    val term = query.trim()
    if (term.isEmpty()) return null
    val index = text.lineSequence().indexOfFirst { it.contains(term, ignoreCase = true) }
    return if (index < 0) null else index + 1
}
