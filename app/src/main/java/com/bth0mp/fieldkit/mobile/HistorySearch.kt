package com.bth0mp.fieldkit.mobile

internal val ThreadLog.label get() = title.ifBlank { turns.firstOrNull()?.question ?: "Empty chat" }

internal fun ThreadLog.organized(name: String, pin: Boolean, folder: String = project): ThreadLog {
    require(name.length <= 80 && folder.length <= 40)
    return copy(title = name.trim(), pinned = pin, project = folder.trim())
}

internal fun List<ThreadLog>.pinnedFirst() = sortedByDescending { it.pinned }

internal fun List<ThreadLog>.projects() = map { it.project }.filter { it.isNotEmpty() }.distinct().sorted()
internal fun List<ThreadLog>.inProject(name: String?) = if (name == null) this else filter { it.project == name }

internal data class HistoryHit(val log: ThreadLog, val index: Int, val field: String, val preview: String)

// Inspect only stored strings. No inference, open document, additional index or network required.
internal fun searchTurns(logs: List<ThreadLog>, query: String, checkActive: () -> Unit = {}): Sequence<HistoryHit> = sequence {
    val term = query.trim()
    if (term.isEmpty()) return@sequence
    for (log in logs.asSequence().filterNot { it.temporary }) for (i in log.turns.indices.reversed()) {
        checkActive()
        val turn = log.turns[i]
        fun match(label: String, text: String): HistoryHit? {
            val at = text.indexOf(term, ignoreCase = true)
            if (at < 0) return null
            var start = maxOf(0, at - 30)
            if (text[start].isLowSurrogate() && start > 0) start--
            var end = minOf(text.length, start + 136)
            if (end < text.length && text[end].isLowSurrogate()) end--
            val snippet = (if (start > 0) "…" else "") + text.substring(start, end).replace('\n', ' ') +
                (if (end < text.length) "…" else "")
            return HistoryHit(log, i, label, snippet)
        }
        val hit = match("Question", turn.question) ?: match(turn.answerLabel, turn.answer)
            ?: match("Source", turn.reference) ?: match("Passage", turn.excerpt)
            ?: if (i == 0) match("Title", log.title) else null
        if (hit != null) yield(hit)
    }
}