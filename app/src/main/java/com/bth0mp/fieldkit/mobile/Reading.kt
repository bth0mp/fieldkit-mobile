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
private val italic = SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)

// Length through the list marker ("- ", "* ", "1. " or "1) ") after any indent, or 0 for a plain line.
private fun listMarkerEnd(line: String): Int {
    val indent = line.length - line.trimStart(' ').length
    if (line.startsWith("- ", indent) || line.startsWith("* ", indent)) return indent + 2
    val digits = line.substring(indent).takeWhile { it.isDigit() }.length
    val mark = line.getOrNull(indent + digits)
    val spaced = line.getOrNull(indent + digits + 1) == ' '
    return if (digits in 1..3 && (mark == '.' || mark == ')') && spaced) indent + digits + 2 else 0
}

// Counts the characters the italic search reads. A test checks the count, so the work stays linear.
internal class FormatSteps { var count = 0 }

// The stars that can close an italic span on one line, in order. A star inside a complete code span is not one.
// For this search, backticks are paired from the italic's opening star onwards. Pairing from the start of the
// line would be wrong: a backtick before the opener may have been shown as bold text and opens nothing. The
// pairing only decides where the span ends. Inside the span the renderer shows backticks as typed.
// A star is outside every complete code span when as many backticks stand before it as before the opener,
// counted as even or odd, or when no backtick follows it. Hence one list for each case.
internal class ItalicClosers(private val line: String, private val steps: FormatSteps) {
    // odd[i]: an odd number of backticks stand before position i.
    private val odd = BooleanArray(line.length + 1)
    private val stars = arrayOf(ArrayList<Int>(), ArrayList<Int>())
    private val next = IntArray(2)

    init {
        steps.count += line.length
        val lastTick = line.lastIndexOf('`')
        for (j in line.indices) {
            odd[j + 1] = odd[j] != (line[j] == '`')
            if (j > 0 && line[j] == '*' && line[j - 1] != ' ' && line[j - 1] != '*' && line.getOrNull(j + 1) != '*') {
                if (j > lastTick || !odd[j]) stars[0].add(j)
                if (j > lastTick || odd[j]) stars[1].add(j)
            }
        }
    }

    // Searches on one line start further on each time, so each pointer only moves forward.
    fun from(start: Int): Int {
        val side = if (odd[start]) 1 else 0
        val list = stars[side]
        while (next[side] < list.size && list[next[side]] < start) { next[side]++; steps.count++ }
        return if (next[side] < list.size) list[next[side]] else -1
    }
}

// Presentation only. No HTML, URI handlers, image requests or regex backtracking.
internal fun responseText(raw: String, steps: FormatSteps = FormatSteps()): AnnotatedString {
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
            val listEnd = listMarkerEnd(line)
            if (listEnd > 0) {
                val indent = line.length - line.trimStart(' ').length
                append(" ".repeat(indent))
                if (line[indent] == '-' || line[indent] == '*') append("• ") else append(line.substring(indent, listEnd))
                i = listEnd
            }
            val closers by lazy { ItalicClosers(line, steps) }
            while (i < line.length) {
                val marker = when {
                    line[i] == '`' -> "`"
                    line.startsWith("**", i) -> "**"
                    line[i] == '*' && (line.getOrNull(i + 1) ?: ' ') != ' ' -> "*"
                    else -> { append(line[i++]); continue }
                }
                val start = i + marker.length
                val end = if (marker == "*") closers.from(start) else line.indexOf(marker, start)
                if (end <= start) { append(marker); i = start; continue }
                withStyle(when (marker) { "`" -> code; "*" -> italic; else -> strong }) { append(line.substring(start, end)) }
                i = end + marker.length
            }
        }
    }.takeUnless { it.isBlank() } ?: AnnotatedString(raw)
}
