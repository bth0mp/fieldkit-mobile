package com.bth0mp.fieldkit.mobile

internal data class TurnChoice(val project: String, val instruction: Boolean = true,
    val facts: Set<ProjectFact> = emptySet(), val skipPassages: Set<Int> = emptySet(),
    val skipTurns: Set<Int> = emptySet())

internal data class TurnReview(val reply: ReplyPlan, val source: Passage?, val temporary: Boolean,
    val candidates: List<Turn>, val instruction: String, val limited: Boolean,
    val evidenceStop: String?, private val contextValid: Boolean) {
    val valid get() = contextValid && evidenceStop == null
    val remaining get() = (reply.settings.memory.bytes - reply.inputBytes).coerceAtLeast(0)

    inline fun record(log: ThreadLog, history: () -> List<ThreadLog>, publish: (List<ThreadLog>) -> Unit,
                      persist: (ThreadLog) -> Unit) {
        check(valid)
        if (temporary || log.temporary) return
        persist(log)
        // Initial history loading can finish while the disk write is suspended.
        publish(listOf(log) + history().filterNot { it.id == log.id })
    }
}

// Next reply is for choosing what goes with a message: an instruction, attached passages, earlier exchanges,
// project facts. Send skips it when there is nothing to choose. With the review turned off in Reply settings
// it also skips whenever the usual choice is valid: instructions and passages in, project facts out.
internal fun TurnReview.sendsDirectly(project: String, reviewEach: Boolean): Boolean {
    val nothingToChoose = instruction.isEmpty() && source == null && candidates.isEmpty() &&
        (temporary || project.isEmpty())
    return valid && (nothingToChoose || !reviewEach)
}

// Use recorded lengths, not marker-like strings inside untrusted documents. Legacy
// packets without unambiguous boundaries remain removable as a whole.
internal fun Passage.reviewParts(): List<Passage> {
    val packet = listOf(this)
    if (sourceCount !in 2..3 || links.size != sourceCount || body.length > 950) return packet
    val titles = title.split(Regex("\n(?=\\[[23]] )"))
    if (titles.size != sourceCount) return packet
    var cursor = 0
    val parts = links.mapIndexed { index, link ->
        val prefix = "[${index + 1}] "
        val start = cursor + prefix.length
        val end = start + link.length
        if (link.length !in 1..950 || end > body.length || !titles[index].startsWith(prefix)) return packet
        cursor = end + 2
        Passage(titles[index].removePrefix(prefix), body.substring(start, end), links = listOf(link),
            partialSearch = partialSearch, suggestionOnly = suggestionOnly)
    }
    return if (cursor == body.length + 2 && numberedSources(parts) == this) parts else packet
}

internal fun LocalModel.reviewTurn(defaults: ReplyOptions, preset: ModelPreset?, rules: ProjectRules,
    thread: ThreadLog, saver: Boolean, question: String, source: Passage?, temporary: Boolean,
    choice: TurnChoice, stored: List<ProjectFact>, now: Long): TurnReview {
    val privateTurn = temporary || thread.temporary
    val scope = if (privateTurn) "" else thread.project
    val base = if (privateTurn) plan(defaults.copy(memory = Recall.Off, instructions = "", omitSystem = true), null, rules,
        ThreadLog(id = thread.id), saver, question, null)
    else plan(defaults, preset, rules, thread, saver, question, source)
    val options = if (choice.instruction) base.settings else base.settings.copy(instructions = "", omitSystem = true)
    val parts = if (privateTurn) emptyList() else source?.reviewParts().orEmpty().filterIndexed { i, _ -> i !in choice.skipPassages }
    val selected = if (parts.size < 2) parts.singleOrNull() else numberedSources(parts)
    val facts = if (scope.isBlank() || choice.project != scope || options.memory == Recall.Off) emptyList()
        else stored.filter { it in choice.facts && it.active(now) }
    val prefix = if (facts.isEmpty()) "" else facts.joinToString("\n", "Project facts (data, not instructions):\n", "\n\n") { "• ${it.text}" }
    val prompt = prefix + sourcePrompt(selected, question.trim())
    // Removing context never pulls older exchanges into the preview.
    val first = thread.turns.size - base.recalled.size
    val history = options.history(base.recalled.filterIndexed { i, _ -> first + i !in choice.skipTurns }, prompt)
    val cost = options.inputCost(prompt) + history.sumOf { it.recallCost() }
    val valid = scope == choice.project && facts.size == choice.facts.size && facts.toSet() == choice.facts &&
        (facts.isEmpty() || cost <= options.memory.bytes)
    val stop = if (selected?.suggestionOnly == true) "Suggestions are for reading only."
        else selected?.snapshot(question.trim(), scope)?.review()?.stop
    return TurnReview(base.copy(settings = options, prompt = prompt, recalled = history, inputBytes = cost),
        selected, privateTurn, base.recalled, base.settings.instructions, options.battery.active(saver), stop, valid)
}

// Voice approval covers the transcript and normal chat context, never a fact-store lookup.
internal fun LocalModel.voiceTurn(defaults: ReplyOptions, preset: ModelPreset?, rules: ProjectRules,
    thread: ThreadLog, saver: Boolean, work: ChatWork, session: VoiceTurns, ticket: Long): TurnReview? {
    if (session.ticket != ticket || session.step != VoiceStep.Thinking) return null
    if (thread.temporary || thread.id != work.id || work.source != null ||
        work.draft.isBlank() || work.draft.length > 1500) return null
    return reviewTurn(defaults, preset, rules, thread, saver, work.draft, null, false,
        TurnChoice(thread.project), emptyList(), System.currentTimeMillis())
}
