package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

// The pinned instruction models use ChatML. Never interpret a delimiter from a source as a role.
internal fun ReplyOptions.chatInput(history: List<Turn>, prompt: String) =
    chatMl(instructions.takeUnless { omitSystem }, history, prompt)

internal fun chatMl(system: String?, history: List<Turn>, prompt: String) = buildString {
    fun message(role: String, body: String) {
        append("<|im_start|>").append(role).append('\n')
        append(body.replace("<|", "< |")).append("<|im_end|>\n")
    }
    if (system != null) message("system", system.ifBlank { "You are a helpful assistant." })
    history.forEach { message("user", it.question); message("assistant", it.answer) }
    message("user", prompt)
    append("<|im_start|>assistant\n")
}.encodeToByteArray()

internal suspend fun LocalModel.replyGguf(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                         limit: Int = options.ggufLimit, requireComplete: Boolean = false,
                                         display: (String) -> Unit): String {
    return generateGguf(root, options, history, prompt, limit, display = display).usable(limit, requireComplete)
}

internal enum class ReplyStop(val label: String) {
    Complete("Completed"), Length("Cut off at length limit"), Loop("Stopped for repetition")
}

// One word twelve times in a row at the end of a reply. Lines, bullets, numbers and code are judged by repeatStart.
private val wordLoop = Regex("""(?:^| )(\p{L}{2,32})(?: +\1){11} *$""", RegexOption.IGNORE_CASE)
// The same anywhere in a text, however long the run is.
private val wordRun = Regex("""(?<!\p{L})(\p{L}{2,32})(?: +\1){11,}(?!\p{L})""", RegexOption.IGNORE_CASE)
private val spaces = Regex(" +")

internal class WordRun(val word: String, val times: Int, val firstEnd: Int)

// A run of one word that a reply ends with: the word, how often, and where its first copy ends.
// Null inside a ``` code block, where a repeated word can be data.
internal fun wordRunAtEnd(text: String): WordRun? {
    val match = wordLoop.find(text, maxOf(0, text.length - 512)) ?: return null
    if (text.lineSequence().count { it.trimStart().startsWith("```") } % 2 == 1) return null
    val word = match.groupValues[1]
    var start = checkNotNull(match.groups[1]).range.first
    var times = 12
    // A piece can bring several words, so the run may have begun before the twelve that matched.
    while (true) {
        var end = start
        while (end > 0 && text[end - 1] == ' ') end--
        val from = end - word.length
        if (end == start || from < 0 || !text.regionMatches(from, word, 0, word.length, ignoreCase = true) ||
            (from > 0 && text[from - 1].isLetter())) break
        start = from
        times++
    }
    return WordRun(word, times, start + word.length)
}

// Where a word began to repeat: the end of its first copy.
internal fun wordLoopStart(text: String) = wordRunAtEnd(text)?.firstEnd

private fun String.times(part: String): Int {
    var count = 0
    var at = indexOf(part)
    while (at >= 0) { count++; at = indexOf(part, at + 1) }
    return count
}

// What the user's own message says more than once (a list to tidy, a chant) may be said back as often.
internal class Echo(private val message: String) {
    private val lines = said("$message\n").groupingBy { it.words }.eachCount().filterValues { it > 1 }
    private val words = wordRun.findAll(message).groupBy({ it.groupValues[1].lowercase() }) {
        it.value.trim().split(spaces).size
    }.mapValues { it.value.max() }

    fun line(words: String, times: Int) = times <= (lines[words] ?: 0)
    fun word(run: WordRun) = run.times <= (words[run.word.lowercase()] ?: 0)
    fun run(text: String, tail: String) = message.contains(tail) && text.times(tail) <= message.times(tail)
}

// Decides after each piece of a reply whether the reply has started to repeat itself, and where to cut it.
// Off never stops a reply.
internal class LoopGuard(repetition: Repetition, message: String) {
    private val echo = if (repetition == Repetition.Off) null else Echo(message)

    fun cutAt(reply: String): Int? {
        val echo = echo ?: return null
        return repeatStart(reply, echo) ?: wordRunAtEnd(reply)?.takeUnless(echo::word)?.firstEnd
    }
}

// The end of a sentence or of a line.
private val pause = Regex("""(?<=[.!?])\s+|\s*\n\s*""")
// A number that closes a sentence: "... canister 42."
private val closingNumber = Regex("""(?:^|\s)\(?(\d{1,3})[.)]$""")
// A list number that stays attached to its line: "1) ", "(1) " or "1: ". "1. " is split off as its own part.
private val leadingNumber = Regex("""^\s*\(?\d{1,3}[):]\s+""")
private val notWord = Regex("""[^\p{L}\p{N}]+""")
private const val LONG_RUN = 72

// A finished sentence or line, compared by its words. `end` is where it stops in the reply.
private class Said(val words: String, val end: Int, val code: Boolean) {
    val count = words.count { it == ' ' } + 1
}

private class Part(val text: String, val end: Int, val code: Boolean) {
    val closing = if (code) null else closingNumber.find(text)
    val number = closing?.groupValues?.get(1)?.toInt()
}

// The finished sentences and lines of a reply. The last one counts only when something follows it.
private fun said(text: String): List<Said> {
    val parts = ArrayList<Part>()
    var from = 0
    var fenced = false
    for (gap in pause.findAll(text)) {
        val part = text.substring(from, gap.range.first)
        from = gap.range.last + 1
        if (part.trimStart().startsWith("```")) fenced = !fenced else parts.add(Part(part, gap.range.first, fenced))
    }
    return parts.mapIndexedNotNull { i, part ->
        val number = part.number
        // Closing numbers that count up number a list written on one line: "... canister 42. Bear spray
        // canister 43." They belong to the next item. "Boil for 5. Boil for 10." are two different sentences.
        val numbering = number != null &&
            (parts.getOrNull(i - 1)?.number == number - 1 || parts.getOrNull(i + 1)?.number == number + 1)
        val body = if (numbering) part.text.substring(0, checkNotNull(part.closing).range.first) else part.text
        val line = if (part.code) body else leadingNumber.replace(body, "")
        val words = notWord.replace(line.lowercase(), " ").trim()
        // Rows of numbers, table borders and brackets are not sentences.
        if (words.none { it.isLetter() }) null else Said(words, part.end - (part.text.length - body.length), part.code)
    }
}

// Where to cut a reply that repeats itself, or null. Everything before that place is kept.
//   - the same sentence or line three times in a row (six times for a single word): kept up to the first copy
//   - a group of up to six sentences or lines three times in a row: kept up to the first copy of the group
//   - a sentence of three or more words for the fourth time, when two in five sentences so far are repeats:
//     only that fourth copy is cut. The first three stay, because the sentences between them can differ
//   - the last 72 characters for the third time (kept up to the sentence before their second copy)
// Bullets and list numbers are ignored, so "4. Bear spray" repeats "3. Bear spray". Lines that only share a
// pattern ("Item 1", "Item 2") are different lines. An unfinished last sentence does not count.
// Inside a ``` code block, where the same line is often written several times on purpose, only six
// identical lines in a row and the 72-character rule apply.
// With an echo, a line or run that the user's message repeats may come back as often as the message has it.
internal fun repeatStart(text: String, echo: Echo? = null): Int? {
    val said = said(text)
    val total = said.size
    fun echoed(line: Said) = echo != null && echo.line(line.words, said.count { it.words == line.words })
    if (total > 0) {
        val last = said[total - 1]
        var run = 1
        while (run < total && said[total - 1 - run].words == last.words) run++
        if (run >= (if (last.count > 1 && !last.code) 3 else 6) && !echoed(last)) return said[total - run].end
        if (!last.code) {
            for (size in 2..6) {
                var times = 1
                while ((times + 1) * size <= total && (0 until size).all { said[total - 1 - it].words == said[total - 1 - it - times * size].words }) times++
                if (times >= 3 && (1..size).sumOf { said[total - it].count } >= 3 &&
                    !(1..size).all { echoed(said[total - it]) }) return said[total - (times - 1) * size - 1].end
            }
            val prose = said.filter { !it.code }
            val repeats = prose.size - prose.distinctBy { it.words }.size
            if (last.count >= 3 && repeats * 5 >= prose.size * 2 && prose.count { it.words == last.words } >= 4 &&
                !echoed(last)) return said[total - 2].end
        }
    }
    if (text.length < 3 * LONG_RUN) return null
    val tail = text.substring(text.length - LONG_RUN)
    // A table border or a row of dashes is not a sentence.
    if (tail.count { it.isLetter() } < LONG_RUN / 4) return null
    val first = text.indexOf(tail)
    val apart = text.indexOf(tail, first + LONG_RUN)
    if (apart < 0 || text.indexOf(tail, apart + LONG_RUN) < 0) return null
    if (echo != null && echo.run(text, tail)) return null
    // What repeats can be shorter than the run, and then it comes back sooner than one run later.
    val second = text.indexOf(tail, first + 1)
    // The second copy began where the two stop matching, reading backwards. Keep the whole sentences before it.
    var back = 0
    while (back < first && text[first - back - 1] == text[second - back - 1]) back++
    val copy = second - back
    return said.lastOrNull { it.end <= copy }?.end ?: copy
}
internal data class Generated(val text: String, val stop: ReplyStop) {
    fun usable(limit: Int, requireComplete: Boolean): String {
        if (requireComplete && (stop != ReplyStop.Complete || '\uFFFD' in text))
            throw IncompleteEdit(limit, repeated = stop == ReplyStop.Loop)
        return text.trimEnd('\uFFFD').trim().also { check(it.isNotBlank()) }
    }
}

// With keep, the model and its context stay loaded for the next reply (see keptReply).
internal suspend fun LocalModel.generateGguf(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                            limit: Int = options.ggufLimit, keep: Boolean = false,
                                            display: (String) -> Unit = {}) =
    runVerified(root, options, history, prompt, limit, currentCoroutineContext(), false, keep, display = display)

// Synchronous: diagnostic calls must stay inside the native trial's stack frame.
// `trial` lends the weights of a speed-test series and must run inside NativeCpu.trial. `timed` is any
// speed-test run, single or in a series.
internal fun LocalModel.runVerified(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                    limit: Int, task: kotlin.coroutines.CoroutineContext, trial: Boolean,
                                    keep: Boolean = false, timed: Boolean = trial, display: (String) -> Unit): Generated {
    check(!(trial && keep) && (timed || !trial))
    task.ensureActive()
    val verified = verifyForRun(root, this, timed) { task.ensureActive() }
    check(isGgufChat() && verified == ModelCheck.Verified)
    task.ensureActive()
    val buffer = ByteArrayOutputStream()
    val guard = LoopGuard(options.repetition, prompt)
    var cut: Int? = null
    val sink = NativeCpu.Sink { piece ->
        if (task.isActive && piece.isNotEmpty()) {
            buffer.write(piece)
            // A token may end midway through a UTF-8 code point.
            val reply = buffer.toString("UTF-8")
            if (!reply.endsWith('\uFFFD')) {
                display(reply)
                cut = guard.cutAt(reply)
                if (cut != null) return@Sink false
            }
        }
        task.isActive
    }
    val file = location(root)
    val input = options.chatInput(history, prompt)
    val heat = options.style.heat?.toFloat() ?: 0.0f
    val code = if (keep) {
        keptReply.begin()
        keptModel.started(file)
        try {
            NativeCpu.converse(file.absolutePath, file.keepStamp(), input, limit, heat, options.repetition.factor, sink)
        } finally { keptReply.end() }
    } else {
        // A reply that loads its own copy lets go of what is kept first. If a kept reply is still running,
        // which the app's own one-at-a-time rule prevents, the kept copy goes when that reply ends.
        keptReply.release()
        NativeCpu.generate(file.absolutePath, input, limit, heat, options.repetition.factor, trial, sink)
    }
    task.ensureActive() // user Stop always wins over an automatic stop
    val stop = when (code) {
        0 -> ReplyStop.Complete
        1 -> ReplyStop.Length
        2 -> ReplyStop.Loop
        else -> error("Unexpected engine result")
    }
    val text = buffer.toString("UTF-8")
    // Keep one copy of what was being repeated.
    return Generated((cut?.let { text.take(it) } ?: text).trim(), stop)
}
