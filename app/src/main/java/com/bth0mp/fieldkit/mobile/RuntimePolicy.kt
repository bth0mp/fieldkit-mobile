package com.bth0mp.fieldkit.mobile

internal enum class Repetition(val factor: Float) { Off(1f), Mild(1.05f), Strong(1.12f) }

// Before Mild became the default, every save of the reply settings wrote "Off", chosen or not.
// Such a value counts as not set until the settings are saved again.
internal fun savedRepetition(name: String?, chosen: Boolean) =
    Repetition.entries.find { it.name == name }?.takeUnless { it == Repetition.Off && !chosen } ?: Repetition.Mild

internal data class InputBudget(val bytes: Int, val maxInput: Int?) {
    // Approximate byte-pair compression. Never drop input or block a send on this basis.
    private val estimate get() = (bytes + 2) / 3
    val label get() = "Input estimate: ~$estimate tokens ($bytes bytes)" + when {
        maxInput == null -> " before LiteRT formatting · context depends on the model"
        else -> " · $maxInput tokens available before the reply" +
            if (estimate > maxInput || bytes > 32768) ". May not fit. Reduce memory or shorten the question." else ""
    }
}

internal fun ReplyPlan.budget(gguf: Boolean) = if (gguf)
    InputBudget(settings.chatInput(recalled, prompt).size, 4096 - settings.ggufLimit)
else InputBudget(settings.inputCost(prompt) + recalled.sumOf { it.question.encodeToByteArray().size + it.answer.encodeToByteArray().size }, null)

internal data class WritingPolicy(val mode: BatteryMode, val saver: Boolean) {
    val limited get() = mode.active(saver)
    val limit get() = writingLength(limited).tokens!!
    val label get() = "Battery $mode · Android Saver ${if (saver) "on" else "off"} · $limit output tokens max. " +
        "Long edits may cut off. Only complete suggestions can be applied."
}

internal fun writingLength(limited: Boolean) = if (limited) Length.Short else Length.Medium
internal class UnchangedEdit : IllegalStateException()
internal class IncompleteEdit(val limit: Int, val repeated: Boolean = false) : IllegalStateException()
internal class NotShorter : IllegalStateException()
internal class PowerChanged : IllegalStateException()
internal fun writingFailure(e: Exception) = when (e) {
    is PowerChanged -> "Power settings changed. Review the limit and choose an action again."
    is UnchangedEdit -> "No change. The model returned the original text."
    is IncompleteEdit -> if (e.repeated) "Incomplete suggestion. The model began to repeat itself. Nothing applied. Try again or select less text."
        else "Incomplete suggestion (${e.limit} token budget). Nothing applied. Select less text and retry."
    is NotShorter -> "The suggestion was not shorter than the original. Nothing applied. Try again or select less text."
    else -> "Writing failed. Check free memory and the model file, or try less text. Nothing applied."
}
