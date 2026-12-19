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

// One word twelve times in a row. Lines, bullets, numbers and code are judged by repeatStart.
private val wordLoop = Regex("""(?:^| )(\p{L}{2,32})(?: +\1){11} *$""", RegexOption.IGNORE_CASE)
internal fun stuckOnWord(text: String) = wordLoop.containsMatchIn(text.takeLast(512))

// The end of a sentence or of a line.
private val pause = Regex("""(?<=[.!?])\s+|\s*\n\s*""")
// A number that closes a sentence: "... canister 42."
private val closingNumber = Regex("""(?:^|\s)\(?(\d{1,3})[.)]$""")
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
        val words = notWord.replace(body.lowercase(), " ").trim()
        // Rows of numbers, table borders and brackets are not sentences.
        if (words.none { it.isLetter() }) null else Said(words, part.end - (part.text.length - body.length), part.code)
    }
}

// Where a reply started repeating itself, or null. Everything before that place is worth keeping.
//   - the same sentence or line three times in a row (six times for a single word)
//   - a group of up to six sentences or lines three times in a row
//   - a sentence of three or more words for the fourth time, when two in five sentences so far are repeats
//   - the last 72 characters for the third time (kept up to the sentence before their second copy)
// Bullets and list numbers are ignored, so "4. Bear spray" repeats "3. Bear spray". Lines that only share a
// pattern ("Item 1", "Item 2") are different lines. An unfinished last sentence does not count.
// Inside a ``` code block, where the same line is often written several times on purpose, only six
// identical lines in a row and the 72-character rule apply.
internal fun repeatStart(text: String): Int? {
    val said = said(text)
    val total = said.size
    if (total > 0) {
        val last = said[total - 1]
        var run = 1
        while (run < total && said[total - 1 - run].words == last.words) run++
        if (run >= if (last.count > 1 && !last.code) 3 else 6) return said[total - run].end
        if (!last.code) {
            for (size in 2..6) {
                var times = 1
                while ((times + 1) * size <= total && (0 until size).all { said[total - 1 - it].words == said[total - 1 - it - times * size].words }) times++
                if (times >= 3 && (1..size).sumOf { said[total - it].count } >= 3) return said[total - (times - 1) * size - 1].end
            }
            val prose = said.filter { !it.code }
            val repeats = prose.size - prose.distinctBy { it.words }.size
            if (last.count >= 3 && repeats * 5 >= prose.size * 2 && prose.count { it.words == last.words } >= 4) return said[total - 2].end
        }
    }
    if (text.length < 3 * LONG_RUN) return null
    val tail = text.substring(text.length - LONG_RUN)
    // A table border or a row of dashes is not a sentence.
    if (tail.count { it.isLetter() } < LONG_RUN / 4) return null
    val first = text.indexOf(tail)
    val second = text.indexOf(tail, first + LONG_RUN)
    if (second < 0 || text.indexOf(tail, second + LONG_RUN) < 0) return null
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
    runVerified(root, options, history, prompt, limit, currentCoroutineContext(), false, keep, display)

// Synchronous: diagnostic calls must stay inside the native trial's stack frame.
internal fun LocalModel.runVerified(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                    limit: Int, task: kotlin.coroutines.CoroutineContext, trial: Boolean,
                                    keep: Boolean = false, display: (String) -> Unit): Generated {
    check(!(trial && keep))
    task.ensureActive()
    // The speed test reads the file on every run, so its timings stay comparable. A reply reads it once.
    val verified = if (trial) checkModel(root, this) { task.ensureActive() } else checkModelOnce(root, this) { task.ensureActive() }
    check(isGgufChat() && verified == ModelCheck.Verified)
    task.ensureActive()
    val buffer = ByteArrayOutputStream()
    // Text the user sent that already repeats (a list to tidy, a chant) may be repeated back.
    val guard = options.repetition != Repetition.Off && repeatStart("$prompt\n") == null
    var cut: Int? = null
    val sink = NativeCpu.Sink { piece ->
        if (task.isActive && piece.isNotEmpty()) {
            buffer.write(piece)
            // A token may end midway through a UTF-8 code point.
            val reply = buffer.toString("UTF-8")
            if (!reply.endsWith('\uFFFD')) {
                display(reply)
                if (guard) {
                    cut = repeatStart(reply)
                    if (cut != null || stuckOnWord(reply)) return@Sink false
                }
            }
        }
        task.isActive
    }
    val file = location(root)
    val input = options.chatInput(history, prompt)
    val heat = options.style.heat?.toFloat() ?: 0.0f
    val code = if (keep) {
        keptReply.begin()
        try {
            NativeCpu.converse(file.absolutePath, file.length() * 31 + file.lastModified(), input, limit, heat,
                options.repetition.factor, sink)
        } finally { keptReply.end() }
    } else {
        // A reply that loads its own copy does not run beside a kept one.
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
