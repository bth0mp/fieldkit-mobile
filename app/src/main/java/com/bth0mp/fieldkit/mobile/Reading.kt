package com.bth0mp.fieldkit.mobile

import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em

// Main-thread, one per generation. Native cleanup may still deliver a final chunk.
internal class PartialReplyChoice(val draft: String, private val model: String, private val source: Passage?,
                                  private val project: String = "") {
    // A later token can change a number or finish a quote. Only unsourced text may stream.
    fun preview(output: CharSequence): String? = if (source == null) output.toString() else null

    var requested = false
        private set
    var partial: Turn? = null
        private set

    fun request(output: String): Boolean {
        if (requested) return false
        requested = true
        if (output.isNotBlank()) partial = reviewedReply(draft.trim(), output, model, source, project, partial = true)
        return true
    }

    private enum class Choice { Open, Keeping, Discarded }
    private var choice = Choice.Open

    fun beginKeep(thread: ThreadLog): ThreadLog? {
        val turn = partial ?: return null
        if (choice != Choice.Open || thread.project != project) return null
        choice = Choice.Keeping
        return thread.copy(turns = thread.turns + turn)
    }

    fun saveFailed() {
        if (choice == Choice.Keeping) choice = Choice.Open
    }

    fun discard(): Boolean {
        if (choice != Choice.Open || partial == null) return false
        choice = Choice.Discarded
        return true
    }
}

internal val Turn.answerLabel get() = if (partial) "Partial answer" else "Answer"
internal val Turn.labeledAnswer get() = if (partial) "$answerLabel\n$answer" else answer

internal data class ReadingPosition(val index: Int, val offset: Int) {
    // Appending a line changes canScrollForward, but doesn't move the first visible pixel.
    fun follow(wasFollowing: Boolean, previous: ReadingPosition, atEnd: Boolean): Boolean =
        atEnd || (wasFollowing && (index > previous.index || index == previous.index && offset >= previous.offset))
}

// Only the moment a send starts returns to the end. Scrolling back during the reply still pauses following.
internal fun resumesFollowing(wasSending: Boolean, sending: Boolean): Boolean = sending && !wasSending

private val strong = SpanStyle(fontWeight = FontWeight.Bold)
private val code = SpanStyle(fontFamily = FontFamily.Monospace)
private val title = SpanStyle(fontWeight = FontWeight.Bold, fontSize = 1.12.em)

// Presentation only. No HTML, URI handlers, image requests or regex backtracking.
internal fun responseText(raw: String): AnnotatedString {
    if (raw.length > 32_768) return AnnotatedString(raw)
    val lines = raw.lineSequence().take(513).toList()
    val fences = lines.filter { it.startsWith("```") }
    if (lines.size > 512 || fences.size % 2 != 0) return AnnotatedString(raw)
    for ((index, fence) in fences.withIndex()) {
        val language = fence.substring(3).trimEnd()
        if (index % 2 == 1 && language.isNotEmpty()) return AnnotatedString(raw)
        if (language.length > 24 || language.any { !it.isLetterOrDigit() && it !in "-+#_" }) return AnnotatedString(raw)
    }
    return buildAnnotatedString {
        var fenced = false
        var first = true
        for (line in lines) {
            if (line.startsWith("```")) { fenced = !fenced; continue }
            if (!first) append('\n')
            first = false
            if (fenced) { withStyle(code) { append(line) }; continue }
            val heading = line.takeWhile { it == '#' }.length
            if (heading in 1..6 && line.getOrNull(heading) == ' ') {
                withStyle(title) { append(line.substring(heading + 1)) }
                continue
            }
            var i = 0
            if (line.startsWith("- ") || line.startsWith("* ")) { append("• "); i = 2 }
            while (i < line.length) {
                val marker = when {
                    line[i] == '`' -> "`"
                    line.startsWith("**", i) -> "**"
                    else -> { append(line[i++]); continue }
                }
                val start = i + marker.length
                val end = line.indexOf(marker, start)
                if (end <= start) { append(marker); i = start; continue }
                withStyle(if (marker == "`") code else strong) { append(line.substring(start, end)) }
                i = end + marker.length
            }
        }
    }.takeUnless { it.isBlank() } ?: AnnotatedString(raw)
}
