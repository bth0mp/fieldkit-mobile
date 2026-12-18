package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

// A single confirmed answer. Serialize engine callbacks with Stop and lifecycle events.
internal class SpeechSession(answer: String, private val finished: (String?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val playback = SpeechPlayback(speechChunks(answer, TextToSpeech.getMaxSpeechInputLength()))
    private val requested = Locale.getDefault()
    private var engine: TextToSpeech? = null
    private var selected: String? = null
    private val unavailable = "No offline voice is available for ${requested.displayLanguage}. Check your Android text-to-speech settings."

    fun start(context: Context) {
        try {
            engine = TextToSpeech(context.applicationContext) { status ->
                // Initialization can fail synchronously, before the constructor returns.
                main.post {
                    if (engine != null) {
                        if (status == TextToSpeech.SUCCESS) advance(null) else finish(unavailable)
                    }
                }
            }
        } catch (_: RuntimeException) { finish(unavailable) }
    }

    private fun Voice.offline(availability: Int): Boolean =
        SpeechVoice(locale, isNetworkConnectionRequired).usable(requested, availability, features)

    private fun advance(completed: String?) {
        val tts = engine ?: return
        if (completed != playback.id) return
        try {
            val text = playback.next(completed) ?: return finish(null)
            val availability = tts.isLanguageAvailable(requested)
            if (completed == null) {
                val voice = tts.voices?.filter { it.offline(availability) }
                    ?.maxByOrNull { it.locale == requested } ?: return finish(unavailable)
                if (tts.setVoice(voice) != TextToSpeech.SUCCESS ||
                    tts.setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS) return finish(unavailable)
                selected = voice.name
            }
            // Never send text to a substituted default or a voice awaiting installation.
            val current = tts.voice ?: return finish(unavailable)
            if (current.name != selected || !current.offline(availability)) return finish(unavailable)
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, playback.id) != TextToSpeech.SUCCESS) {
                finish(unavailable)
            }
        } catch (_: RuntimeException) { finish(unavailable) }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit
        override fun onDone(utteranceId: String) { main.post { advance(utteranceId) } }
        override fun onError(utteranceId: String) {
            main.post { if (engine != null && playback.id == utteranceId) finish("Could not read this answer offline.") }
        }
        override fun onStop(utteranceId: String, interrupted: Boolean) {
            main.post { if (engine != null && playback.id == utteranceId) finish(null) }
        }
    }

    private fun finish(error: String?) {
        stop()
        finished(error)
    }

    fun stop() {
        playback.stop()
        val tts = engine ?: return
        engine = null
        runCatching { tts.stop() }
        runCatching { tts.shutdown() }
    }
}
