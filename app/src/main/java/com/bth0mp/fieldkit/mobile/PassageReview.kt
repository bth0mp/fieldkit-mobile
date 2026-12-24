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
// A question about the time of day. "Close a valve", "what time of year", "when did it close" and
// "when do I close the valve" are not.
// A reply that invents a time is still withheld afterwards, so this only has to save the wasted wait.
private val asksTime = Regex("""\b(?:what time (?:is|are|do|does|will|can|should|must)\b""" +
    """|when (?:is|are|do|does|will|can)\s+(?!(?:i|we|you|they|one)\b)[^?.!;\n]{0,80}?\b(?:opens?|closes?|closed|shuts?)\b""" +
    """|(?:opening|closing) (?:hours?|times?)\b|hours of operation\b)""", RegexOption.IGNORE_CASE)
// The form with am or pm comes first, so "9:00 pm" keeps its half of the day.
private val clock = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*([ap])\.?m\b|\b(\d{1,2}):(\d{2})\b|\b(noon|midnight)\b""", RegexOption.IGNORE_CASE)
private val quantity = Regex("""[+−-]?\d+(?:[.:,]\d+)*+%?""")

// "9 pm", "9:00 p.m." and "09:00 PM" are one time: at "9:00", half "p". Without am or pm the half is empty.
private class Time(val at: String, val half: String)
private fun time(match: MatchResult): Time {
    val part = match.groupValues
    return when {
        // "noon" is 12:00 pm and "midnight" is 12:00 am, so each agrees with the clock form of the same time.
        part[6].isNotEmpty() -> if (part[6].lowercase() == "noon") Time("12:00", "p") else Time("12:00", "a")
        part[3].isNotEmpty() -> Time("${part[1].toInt()}:${part[2].ifEmpty { "00" }}", part[3].lowercase())
        else -> Time("${part[4].toInt()}:${part[5]}", "")
    }
}
private val marker = Regex("""\[\d+]""")

// The comparison is literal, so write both sides one way first: one dash, no thousands commas, "%" for percent.
private val dashLike = Regex("[\u2010-\u2015\u2212]")
private val grouping = Regex("""(?<=\d),(?=\d{3}(?!\d))""")
private val percentWord = Regex("""(?<=\d)\s*(?:percent|per cent)\b""", RegexOption.IGNORE_CASE)
private fun canonical(text: String) = percentWord.replace(grouping.replace(dashLike.replace(text, "-"), ""), "%")

private class Literal(val value: String, val start: Int, val end: Int)

// A sign counts only at the start of a value. After a digit or a letter it is a range ("5-10") or a name ("B-12").
private fun literals(text: String) = quantity.findAll(text).map { match ->
    val signed = match.value[0] == '-' || match.value[0] == '+'
    val before = text.getOrNull(match.range.first - 1)
    val keep = before == null || before.isWhitespace() || before in "(=:,;["
    Literal(if (signed && !keep) match.value.drop(1) else match.value, match.range.first, match.range.last + 1)
}.toList()

// "1. 2. 3." is layout, not a claim. Only when at least two lines count up from one, or a single "1." has
// two words after it on its line: a lone "7.", a "1." alone and "1. Yes" can be the answer itself.
private val listItem = Regex("""(?m)^[ \t]*(?:[-*•][ \t]+)?\*{0,2}(?:step[ \t]+)?\(?(\d{1,2})[.):]\*{0,2}[ \t]+(?=\S)""",
    RegexOption.IGNORE_CASE)
private val wordLike = Regex("""[\p{L}\p{N}]+""")
private fun withoutListNumbers(answer: String): String {
    val found = listItem.findAll(answer).toList()
    val items = found.map { it.groupValues[1].toInt() }
    val counted = items.size >= 2 && items.first() == 1 &&
        items.zipWithNext().all { (previous, next) -> next == 1 || next == previous + 1 }
    val single = items.size == 1 && items[0] == 1 && lineWords(answer, found[0].range.last + 1) >= 2
    return if (counted || single) listItem.replace(answer, "") else answer
}

// Words on the rest of the line. Citation markers do not count: "1. Yes [1]." has one word.
private fun lineWords(text: String, from: Int) =
    wordLike.findAll(marker.replace(text.substring(from).substringBefore('\n'), " ")).count()

private val letters = Regex("""\p{L}+""")

// One form for singular and plural and for both spellings: "minutes" and "minute", "inches" and "inch", "litre" and "liter".
private fun unit(word: String): String {
    val low = word.lowercase()
    val single = when {
        low == "feet" -> "foot"
        low.length >= 5 && (low.endsWith("ches") || low.endsWith("shes") || low.endsWith("sses") || low.endsWith("xes")) -> low.dropLast(2)
        low.length >= 4 && low.endsWith('s') && !low.endsWith("ss") && !low.endsWith("us") -> low.dropLast(1)
        else -> low
    }
    return if (single.endsWith("tre")) single.dropLast(2) + "er" else single
}

// The word a number counts: directly after it, as in "5 minutes" or "10-minute".
private fun counted(text: String, end: Int) = letters.find(text, end)?.takeIf { word ->
    word.range.first - end <= 2 && text.substring(end, word.range.first).all { it == ' ' || it == '-' }
}?.let { unit(it.value) }

// Number words as guides write them: "five", "twenty-five", "two hundred".
private val small = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
    "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
private val large = mapOf("hundred" to 100, "thousand" to 1000)
internal fun isNumberWord(word: String) = word in small || word in tens || word in large

// A spelled number and the words it counts: at most three, and only up to the next connecting word, number
// or punctuation. "One hour each day" counts hours, not days, and "no one should" counts nothing.
private class Count(val value: Int, val said: String, val units: List<String>)

private fun counts(text: String): List<Count> {
    val tokens = letters.findAll(text).toList()
    fun word(i: Int) = tokens[i].value.lowercase()
    fun joined(i: Int) = i < tokens.size &&
        text.substring(tokens[i - 1].range.last + 1, tokens[i].range.first).all { it == ' ' || it == '-' }
    val found = ArrayList<Count>()
    var i = 0
    while (i < tokens.size) {
        val first = i
        var value = small.indexOf(word(i)).takeIf { it >= 0 }
            ?: tens.indexOf(word(i)).takeIf { it >= 0 }?.let { (it + 2) * 10 } ?: large[word(i)] ?: -1
        i++
        if (value < 0) continue
        if (value in 20..90 && value % 10 == 0 && joined(i)) {
            val ones = small.indexOf(word(i))
            if (ones in 1..9) { value += ones; i++ }
        }
        if (value in 1..9 && joined(i)) {
            val times = large[word(i)]
            if (times != null) { value *= times; i++ }
        }
        val units = ArrayList<String>()
        var next = i
        while (units.size < 3 && joined(next)) {
            val following = word(next++)
            if (following in unlabelled || isNumberWord(following)) break
            units += unit(following)
        }
        found += Count(value, text.substring(tokens[first].range.first, tokens[i - 1].range.last + 1), units)
    }
    return found
}

// Words that measure. A spelled number before one of these is a claim even when the passage counts nothing.
private val measures = ("second minute hour day week month year drop cup liter milliliter gallon quart pint ounce pound gram " +
    "kilogram milligram mile kilometer meter centimeter millimeter foot inch yard degree percent tablet pill capsule dose " +
    "teaspoon tablespoon time part").split(' ').toSet()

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
        // Restating the user's whole question is not a claim about the source. Part of it could be:
        // "the passage says "the water is safe"" must still be found in the passage.
        val restated = asked.isNotEmpty() && loose(span) == asked
        if (!restated && excerpts.none { it.contains(span) }) return "Quote not in $where: “${span.take(60)}”"
        consumed += 2
    }
    // A cutoff in the middle of a quote cannot establish an exact quotation.
    if (answer.count { it in "\"“”«»" } != consumed) return "Unfinished quotation"
    val validMarkers = (1..sourceCount).map { "[$it]" }
    marker.findAll(answer).firstOrNull { it.value !in validMarkers }?.let { return "Source number not selected: ${it.value}" }
    val text = canonical(marker.replace(excerpts.joinToString("\n"), " "))
    val plain = canonical(marker.replace(withoutListNumbers(answer), " "))
    val given = literals(text)
    val times = clock.findAll(text).map(::time).toList()
    val numbers = given.map { it.value }.toSet() + times.map { it.at }
    val spelled = counts(text)
    // "one minute" in the passage supports "1 minute" in the answer, and the other way round.
    val words = spelled.flatMap { count -> count.units.map { "${count.value}" to it } }.toSet()
    val said = clock.findAll(plain).toList()
    for (literal in literals(plain)) {
        // The digits of a time of day are judged as a time, below.
        val moment = said.firstOrNull { literal.start >= it.range.first && literal.end <= it.range.last + 1 }?.let(::time)
        if (moment != null && (moment.half.isNotEmpty() || moment.at in numbers)) continue
        if (literal.value in numbers) continue
        val next = counted(plain, literal.end)
        if (next == null || (literal.value to next) !in words) return "Number not in $where: ${literal.value}"
    }
    // A number written as a word is a claim when it measures something: a word the passage counts, or a known
    // measure. "One" alone is too common ("one day you may") to check against the list of measures.
    val countedHere = spelled.flatMap { it.units }.toSet() + given.mapNotNull { counted(text, it.end) }
    for (count in counts(plain)) {
        val claimed = count.units.filter { it in countedHere || (count.value != 1 && it in measures) }
        if (claimed.isEmpty() || "${count.value}" in numbers || claimed.any { ("${count.value}" to it) in words }) continue
        return "Number not in $where: ${count.said}"
    }
    // Without am or pm in the answer, any half of the day in the passage will do. With one, it has to be the same.
    said.firstOrNull { match -> time(match).let { now -> times.none { it.at == now.at && (now.half.isEmpty() || it.half == now.half) } } }
        ?.let { return "Time not in $where: ${it.value}" }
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
private val pronouns = "it them they this that these those you we he she".split(' ').toSet()
private val measureAfter = Regex("""[ \u00a0-]{0,2}(°\s?\p{L}{1,3}|\p{L}+)""")

// What each number in a passage is about, and its values. After a name it is the name: "gate 7".
// After a connecting word it is the word before that and the unit after the number, so "boil for 1 minute"
// and "boil for 10 minutes" are both about "boil for … minute", and "wait for 30 minutes" is about something else.
private fun labels(text: String): Map<String, Set<String>> {
    val found = LinkedHashMap<String, MutableSet<String>>()
    for (match in labelled.findAll(text)) {
        val word = match.groupValues[1].lowercase()
        val label = if (word !in unlabelled) word else {
            val measure = measureAfter.matchAt(text, match.range.last + 1)?.groupValues?.get(1) ?: continue
            val clause = text.substring(0, match.range.first).takeLastWhile { it !in ".,;:!?()\n" }
            val subject = letters.findAll(clause).map { it.value.lowercase() }.toList().takeLast(3)
                .lastOrNull { it !in unlabelled && it !in pronouns } ?: continue
            "${unit(subject)} $word … ${if (measure[0] == '°') measure.filterNot { it.isWhitespace() }.lowercase() else unit(measure)}"
        }
        found.getOrPut(label) { LinkedHashSet() } += match.groupValues[2]
    }
    return found
}

internal fun Turn.review(): PassageReview {
    val texts = citations().map { it.saved }.ifEmpty {
        if (sourceCount == 1 && links.isEmpty()) listOf(excerpt) else emptyList()
    }
    val labels = texts.map(::labels)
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
