package com.bth0mp.fieldkit.mobile

// Never copy instructions, questions or project names into per-file preferences.
internal data class ModelPreset(val memory: Recall, val style: Style, val length: Length) {
    fun encode() = "${memory.name}:${style.name}:${length.name}"

    companion object {
        val quick = ModelPreset(Recall.Brief, Style.Default, Length.Short)
    }
}

internal fun ReplyOptions.preset() = ModelPreset(memory, style, length)
internal val LocalModel.presetKey get() = "reply:$sha"
internal fun LocalModel.preset(saved: Map<String, *>): ModelPreset? {
    val value = saved[presetKey] as? String ?: return null
    if (value.length > 64) return null
    val parts = value.split(':')
    if (parts.size != 3) return null
    return ModelPreset(Recall.entries.find { it.name == parts[0] } ?: return null,
        Style.entries.find { it.name == parts[1] } ?: return null,
        Length.entries.find { it.name == parts[2] } ?: return null)
}

internal data class ReplyPlan(val settings: ReplyOptions, val prompt: String, val recalled: List<Turn>,
                             val inputBytes: Int, val outputLimit: Int?) {
    val outputLabel get() = outputLimit?.let { "$it tokens max" } ?: "Model reply limit"
    val memoryLabel get() = if (settings.memory == Recall.Off) "Memory off" else
        "${recalled.size} prior turns · $inputBytes / ${settings.memory.bytes} bytes for recall"
}

internal fun LocalModel.plan(defaults: ReplyOptions, preset: ModelPreset?, rules: ProjectRules,
                             thread: ThreadLog, saver: Boolean, question: String, source: Passage?): ReplyPlan {
    val chosen = preset ?: defaults.preset()
    val options = defaults.copy(
        memory = if (defaults.memory == Recall.Off) Recall.Off else chosen.memory,
        style = chosen.style, length = chosen.length, instructions = defaults.instructions.trim())
    val settings = rules.resolve(options, thread.project).forPower(saver)
    val prompt = sourcePrompt(source, question.trim())
    val history = settings.history(thread.turns, prompt)
    return ReplyPlan(settings, prompt, history, settings.inputCost(prompt) + history.sumOf { it.recallCost() },
        if (isGgufChat()) settings.ggufLimit else settings.length.tokens)
}
