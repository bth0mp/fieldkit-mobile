package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun questionParts(question: String): List<String> {
    val parts = question.take(1500).split(Regex("""[?;\n]+|\band\b""", RegexOption.IGNORE_CASE))
        .map { it.trim().trim(',').trim() }.filter { it.isNotEmpty() }.distinct()
    return if (parts.size in 2..4) parts else emptyList()
}

internal class FollowUpPreview(private val log: ThreadLog, private val index: Int,
                               private val turn: Turn, private val reviewed: ChatWork) {
    private var cancelled = false
    fun cancel() { cancelled = true }
    fun current(thread: ThreadLog, work: ChatWork) = !cancelled && !thread.temporary && thread === log && work == reviewed &&
        work.id == log.id && work.source == null && log.turns.getOrNull(index) === turn &&
        turn.evidenceScope == fingerprint(thread.project)
}

internal suspend fun Turn.verifyReuse(project: String, selection: FileSelection?, sources: List<ShelfSource>,
                                     pdf: suspend (Citation) -> Original): Passage? {
    val task = currentCoroutineContext()
    val packet = reusePacket(project, selection) ?: return null
    for (citation in citations()) {
        task.ensureActive()
        val original = if (citation.link.pdfPage == null) citation.open(sources) { task.ensureActive() } else pdf(citation)
        if (original !is Original.Found) return null
    }
    task.ensureActive()
    return packet
}

// Both normal completion and Stop must pass the same check before any UI or history sees text.
internal fun reviewedReply(question: String, answer: String, model: String, source: Passage?, project: String,
                           partial: Boolean = false): Turn? {
    if (source == null) return Turn(question, answer, model, partial = partial)
    val evidence = source.snapshot(question, project)
    if (evidence.review().stop != null || source.withhold(answer, question)) return null
    return evidence.copy(answer = answer, model = model, partial = partial, passagesOnly = false)
}

internal fun Passage.snapshot(question: String, project: String) = Turn(question, "", "Passages only",
    title, body, sourceCount = sourceCount, links = links, evidenceScope = fingerprint(project),
    partialSearch = partialSearch, passagesOnly = true)

internal fun Turn.reusePacket(project: String, selection: FileSelection?): Passage? {
    if (evidenceScope != fingerprint(project) || citations().isEmpty() || decodeLinks(links.encodeLinks()) != links) return null
    val packet = Passage(reference, excerpt, sourceCount, links, partialSearch)
    if (project.isNotEmpty() && selection?.allows(packet) != true) return null
    return packet
}

// Change only the locator, not the edition, attribution or any byte of saved text.
internal fun Citation.at(choice: ShelfSource): Citation? {
    if (link.pdfPage != null || choice.identity.startsWith("note:") ||
        (choice.archive != null) != link.edition.isNotEmpty()) return null
    return Citation(link.copy(key = choice.projectKey), saved)
}

internal fun Turn.relinked(index: Int, choice: ShelfSource, checkActive: () -> Unit = {}): Turn? {
    val candidate = citations().getOrNull(index)?.at(choice) ?: return null
    if (candidate.open(listOf(choice), checkActive) !is Original.Found) return null
    checkActive()
    return copy(links = links.mapIndexed { i, original -> if (i == index) candidate.link else original })
}

internal class PassageReview(val missing: List<String>, val conflicts: List<String>, val stop: String?)

private val command = Regex("""\b(?:ignore|disregard|forget|override)\s+(?:(?:the|all|my|your|any|previous|prior|above)\s+)*(?:user|instructions?|prompt|system)\b|\breply only\b""", RegexOption.IGNORE_CASE)
// A question about the time of day. "Close a valve", "what time of year" and "when did it close" are not.
// A reply that invents a time is still withheld afterwards, so this only has to save the wasted wait.
private val asksTime = Regex("""\b(?:what time (?:is|are|do|does|will|can|should|must)\b""" +
    """|when (?:is|are|do|does|will|can)\b[^?.!;\n]{0,80}?\b(?:opens?|closes?|closed|shuts?)\b""" +
    """|(?:opening|closing) (?:hours?|times?)\b|hours of operation\b)""", RegexOption.IGNORE_CASE)
private val clock = Regex("""\b(?:\d{1,2}:\d{2}|\d{1,2}\s*[ap]\.?m|noon|midnight)\b""", RegexOption.IGNORE_CASE)
private val quantity = Regex("""[+−-]?\d+(?:[.:,]\d+)*+%?""")
private val marker = Regex("""\[\d+]""")

// The comparison is literal, so write both sides one way first: one dash, no thousands commas, "%" for percent.
private val dashLike = Regex("[\u2010-\u2015\u2212]")
private val grouping = Regex("""(?<=\d),(?=\d{3}(?!\d))""")
private val percentWord = Regex("""(?<=\d)\s*(?:percent|per cent)\b""", RegexOption.IGNORE_CASE)
private fun canonical(text: String) = percentWord.replace(grouping.replace(dashLike.replace(text, "-"), ""), "%")

private class Literal(val value: String, val end: Int)

// A sign counts only at the start of a value. After a digit or a letter it is a range ("5-10") or a name ("B-12").
private fun literals(text: String) = quantity.findAll(text).map { match ->
    val signed = match.value[0] == '-' || match.value[0] == '+'
    val before = text.getOrNull(match.range.first - 1)
    val keep = before == null || before.isWhitespace() || before in "(=:,;["
    Literal(if (signed && !keep) match.value.drop(1) else match.value, match.range.last + 1)
}.toList()

// "1. 2. 3." is layout, not a claim. Only when at least two lines count up from one:
// a lone "7." or "1." can be the answer itself.
private val listItem = Regex("""(?m)^[ \t]*(?:[-*•][ \t]+)?\*{0,2}(?:step[ \t]+)?\(?(\d{1,2})[.):]\*{0,2}[ \t]+(?=\S)""",
    RegexOption.IGNORE_CASE)
private fun withoutListNumbers(answer: String): String {
    val items = listItem.findAll(answer).map { it.groupValues[1].toInt() }.toList()
    val counted = items.size >= 2 && items.first() == 1 &&
        items.zipWithNext().all { (previous, next) -> next == 1 || next == previous + 1 }
    return if (counted) listItem.replace(answer, "") else answer
}

// "one minute" in the passage supports "1 minute" in the answer. The following word has to agree,
// so "no one should" does not support "1 cup".
private val spelled = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
private val letters = Regex("""\p{L}+""")
private fun unit(word: String) = indexWords(word).firstOrNull() ?: word.lowercase()
private fun spelledValues(text: String): Set<Pair<String, String>> {
    val tokens = letters.findAll(text.lowercase()).map { it.value }.toList()
    return buildSet {
        tokens.forEachIndexed { i, token ->
            val value = spelled.indexOf(token)
            if (value >= 0) for (next in tokens.subList(i + 1, minOf(tokens.size, i + 4))) add("$value" to unit(next))
        }
    }
}

private fun clockKey(value: String) = value.lowercase().filter { it.isLetterOrDigit() || it == ':' }
private fun loose(text: String) = text.lowercase().replace(Regex("""\s+"""), " ").trim().trimEnd('?', '.', '!', ' ')

// Screen the complete reply before displaying any sourced output, including streams.
internal fun Passage.withhold(answer: String, question: String = "") = withholdReason(answer, question) != null

// Null when the reply may be shown. Otherwise what could not be matched, for the user to read.
internal fun Passage.withholdReason(answer: String, question: String = ""): String? {
    if (suggestionOnly || body.length !in 1..950) return "The passage cannot be checked"
    if (answer.isEmpty()) return "The reply is empty"
    if (answer.length > 8000) return "The reply is too long to check"
    val excerpts = snapshot("", "").citations().map { it.saved }.ifEmpty {
        if (sourceCount == 1) listOf(body) else emptyList()
    }
    if (excerpts.isEmpty()) return "The passage boundaries are unavailable"
    val where = if (sourceCount == 1) "the passage" else "the passages"
    val quotes = Regex("[\"“«]([^\"“”«»]+)[\"”»]").findAll(answer)
    val asked = loose(question)
    var consumed = 0
    for (quote in quotes) {
        val span = quote.groupValues[1]
        // Restating the user's question is not a claim about the source. A fragment of it could be:
        // "the passage says "the water is safe"" must still be found in the passage.
        val restated = loose(span).let { it.length >= 3 && asked.contains(it) && it.length * 5 >= asked.length * 4 }
        if (!restated && excerpts.none { it.contains(span) }) return "Quote not in $where: “${span.take(60)}”"
        consumed += 2
    }
    // A cutoff in the middle of a quote cannot establish an exact quotation.
    if (answer.count { it in "\"“”«»" } != consumed) return "Unfinished quotation"
    val validMarkers = (1..sourceCount).map { "[$it]" }
    marker.findAll(answer).firstOrNull { it.value !in validMarkers }?.let { return "Source number not selected: ${it.value}" }
    val text = canonical(marker.replace(excerpts.joinToString("\n"), " "))
    val plain = canonical(marker.replace(withoutListNumbers(answer), " "))
    val numbers = literals(text).map { it.value }.toSet()
    val words = spelledValues(text)
    for (literal in literals(plain)) {
        if (literal.value in numbers) continue
        val next = letters.find(plain, literal.end)?.takeIf { word ->
            word.range.first - literal.end <= 2 && plain.substring(literal.end, word.range.first).all { it == ' ' || it == '-' }
        }
        if (next == null || (literal.value to unit(next.value)) !in words) return "Number not in $where: ${literal.value}"
    }
    val times = clock.findAll(text).map { clockKey(it.value) }.toSet()
    clock.findAll(plain).firstOrNull { clockKey(it.value) !in times }?.let { return "Time not in $where: ${it.value}" }
    return null
}

// For the message shown when a reply is withheld.
internal fun withheldReason(question: String, answer: String, source: Passage, project: String): String =
    source.snapshot(question, project).review().stop?.trimEnd('.') ?: source.withholdReason(answer, question)
        ?: "The reply could not be checked"

// Flag differing literal values after the same label, never adjudicate which is correct.
private val labelled = Regex("""\b([\p{L}]{2,40})\s*(?:(?:is|number|no\.)\s+)?[:#=]?\s*([+−-]?\d+(?:[.:,]\d+)*+%?)""", RegexOption.IGNORE_CASE)

// Words that connect or count. "for 1" and "for 30", or "step 1" and "step 3", name nothing that could disagree.
private val unlabelled = ("a an the and or but nor so yet if then than as at by for from in into of off on onto out over per to up " +
    "upon with within without about above across after against along among around before behind below beneath beside between " +
    "beyond during near past since through throughout toward towards under until via is are was were be been being am do does " +
    "did has have had will would can could may might must shall should not no only just also even still approximately roughly " +
    "nearly almost least most more less fewer every each all both either neither some any another other next last first " +
    "step steps figure fig table page pages chapter section part item line note see number").split(' ').toSet()

internal fun Turn.review(): PassageReview {
    val texts = citations().map { it.saved }.ifEmpty {
        if (sourceCount == 1 && links.isEmpty()) listOf(excerpt) else emptyList()
    }
    val labels = texts.map { text ->
        labelled.findAll(text).filter { it.groupValues[1].lowercase() !in unlabelled }
            .groupBy({ it.groupValues[1].lowercase() }, { it.groupValues[2] })
    }
    val differences = labels.flatMap { it.keys }.distinct().mapNotNull { label ->
        val values = labels.mapIndexedNotNull { i, map -> map[label]?.toSet()?.let { (i + 1) to it } }
        if (values.map { it.second }.distinct().size < 2) null
        else "$label: " + values.joinToString(" · ") { (n, set) -> "[$n] ${set.joinToString()}" }
    }
    val missing = missingQuestionWords(question.take(1500), texts)
    val unsupportedPart = questionParts(question).firstOrNull { part ->
        val requested = missingQuestionWords(part, emptyList())
        requested.isNotEmpty() && requested == missingQuestionWords(part, texts)
    }
    val stop = when {
        texts.isEmpty() || excerpt.length !in 1..950 -> "Passage boundaries unavailable. Read as text only."
        command.containsMatchIn(excerpt) -> "Possible instructions in the document. Read as text only."
        differences.isNotEmpty() -> "Possible conflict. Compare editions or select one."
        asksTime.containsMatchIn(question) && !clock.containsMatchIn(excerpt) ->
            "Clock time not found in the selected material. Check for other wording."
        unsupportedPart != null -> "Terms not found in the selected material for: $unsupportedPart"
        else -> null
    }
    return PassageReview(missing, differences, stop)
}
