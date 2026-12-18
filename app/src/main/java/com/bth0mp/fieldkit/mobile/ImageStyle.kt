package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

internal enum class RenderPhase { Drawing, Discarding, Saving }

// Main-thread transitions. Native drawing cannot be interrupted; keep the engine
// occupied until it returns, even when the user no longer wants the result.
internal class ImageRender private constructor(private val prompt: String) {
    companion object {
        fun start(style: ImageStyle, draft: String, expected: String, fit: Fit): ImageRender? {
            if (!fit.allowed || style.preview(draft) != expected) return null
            return ImageRender(expected)
        }
    }

    var phase by mutableStateOf(RenderPhase.Drawing)
        private set

    fun discard() {
        if (phase == RenderPhase.Drawing) phase = RenderPhase.Discarding
    }

    suspend fun <T : Any> run(draw: suspend (String) -> T, save: suspend (T) -> Unit): T? {
        if (phase != RenderPhase.Drawing) return null
        val image = draw(prompt)
        if (phase != RenderPhase.Drawing) return null
        phase = RenderPhase.Saving
        save(image)
        return image
    }
}

internal enum class ImageStyle(val label: String, private val prefix: String) {
    Plain("No style", ""),
    Ink("Trail ink", "fine pen hatching, warm paper, field sketch of "),
    Wash("Rain wash", "soft watercolor, misty blue shadows, wet brush painting of "),
    Cut("Paper layers", "layered cut paper, crisp silhouettes, tiny cast shadows, scene of "),
    Light("Ember light", "amber rim light, deep violet sky, cinematic photograph of ");

    val room get() = HomeMode.Image.limit - prefix.length

    fun preview(draft: String): String? {
        if (draft.length > HomeMode.Image.limit) return null
        val subject = draft.trim()
        if (subject.length !in 1..room || '\u0000' in subject || !Charsets.UTF_8.newEncoder().canEncode(subject)) return null
        return prefix + subject
    }
}
