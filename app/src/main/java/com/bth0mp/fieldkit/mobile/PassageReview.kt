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
    if (evidence.review().stop != null || source.withhold(answer)) return null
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
private val asksTime = Regex("""\b(?:what time|closing|close[sd]?|opening hours|hours of operation|time of day)\b""", RegexOption.IGNORE_CASE)
private val clock = Regex("""\b(?:\d{1,2}:\d{2}|\d{1,2}\s*[ap]\.?m|noon|midnight)\b""", RegexOption.IGNORE_CASE)
private val quantity = Regex("""[+−-]?\d+(?:[.:,]\d+)*+%?""")
private val marker = Regex("""\[\d+]""")

// Screen the complete reply before displaying any sourced output, including streams.
internal fun Passage.withhold(answer: String): Boolean {
    if (suggestionOnly || body.length !in 1..950 || answer.length !in 1..8000) return true
    val excerpts = snapshot("", "").citations().map { it.saved }.ifEmpty {
        if (sourceCount == 1) listOf(body) else emptyList()
    }
    if (excerpts.isEmpty()) return true
    val quotes = Regex("[\"“«]([^\"“”«»]+)[\"”»]").findAll(answer)
    var consumed = 0
    for (quote in quotes) {
        if (excerpts.none { it.contains(quote.groupValues[1]) }) return true
        consumed += 2
    }
    // A cutoff in the middle of a quote cannot establish an exact quotation.
    if (answer.count { it in "\"“”«»" } != consumed) return true
    val validMarkers = (1..sourceCount).map { "[$it]" }
    if (marker.findAll(answer).any { it.value !in validMarkers }) return true
    val text = marker.replace(excerpts.joinToString("\n"), " ")
    val plain = marker.replace(answer, " ")
    val numbers = quantity.findAll(text).map { it.value }.toSet()
    return quantity.findAll(plain).any { it.value !in numbers } ||
        clock.findAll(plain).any { !text.contains(it.value, ignoreCase = true) }
}

// Flag differing literal values after the same label, never adjudicate which is correct.
private val labelled = Regex("""\b([\p{L}]{2,40})\s*(?:(?:is|number|no\.)\s+)?[:#=]?\s*([+−-]?\d+(?:[.:,]\d+)*+%?)""", RegexOption.IGNORE_CASE)

internal fun Turn.review(): PassageReview {
    val texts = citations().map { it.saved }.ifEmpty {
        if (sourceCount == 1 && links.isEmpty()) listOf(excerpt) else emptyList()
    }
    val labels = texts.map { text -> labelled.findAll(text).groupBy({ it.groupValues[1].lowercase() }, { it.groupValues[2] }) }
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
