package com.bth0mp.fieldkit.mobile

import android.speech.tts.TextToSpeech
import java.util.Locale

internal data class SpeechVoice(val locale: Locale, val network: Boolean) {
    @Suppress("DEPRECATION")
    fun usable(requested: Locale, availability: Int, features: Set<String> = emptySet()): Boolean =
        !network && TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS !in features &&
            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features &&
            locale.language.isNotEmpty() && locale.language == requested.language &&
            availability in TextToSpeech.LANG_AVAILABLE..TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
}

internal fun speechChunks(answer: String, engineLimit: Int): Sequence<String> = sequence {
    val limit = minOf(3000, engineLimit)
    require(limit >= 2)
    var start = 0
    while (start < answer.length) {
        var end = start + minOf(limit, answer.length - start)
        if (end < answer.length) {
            if (answer[end - 1].isHighSurrogate() && answer[end].isLowSurrogate()) end--
            val space = (end - 1 downTo start + limit / 2).firstOrNull { answer[it].isWhitespace() }
            if (space != null) end = space + 1
        }
        val chunk = answer.substring(start, end)
        if (chunk.isNotBlank()) yield(chunk)
        start = end
    }
}

// One outstanding utterance per engine. Null identifies the initial ready callback.
internal class SpeechPlayback(chunks: Sequence<String>) {
    private var remaining: Iterator<String>? = chunks.iterator()
    private var number = 0
    var id: String? = null
        private set

    fun next(completed: String?): String? {
        val parts = remaining ?: return null
        if (completed != id || !parts.hasNext()) return null
        id = (++number).toString()
        return parts.next()
    }

    fun stop() { remaining = null }
}
