package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeoutOrNull

@Suppress("DEPRECATION")
internal fun speechEngine(context: Context): SpeechRecipients? = runCatching {
    val preferred = Settings.Secure.getString(context.contentResolver, Settings.Secure.TTS_DEFAULT_SYNTH)
    val services = context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
    speechRecipients(preferred, services.map { it.serviceInfo.packageName })
}.getOrNull()

// Called on Main under a VoiceFocus lease. Cancellation shuts down pending init as well as speech.
internal suspend fun speakOffline(context: Context, confirmed: SpeechRecipients?, text: String, foreground: () -> Boolean): String? {
    if (confirmed == null || confirmed != speechEngine(context)) return "Voice engines changed. Review them again or continue with text."
    val result = CompletableDeferred<String?>()
    val owner = currentCoroutineContext().job
    // Restarted at each utterance, so a long answer is never cut off, only an engine that stopped responding.
    var deadline = SystemClock.elapsedRealtime() + speechAllowance(0)
    val reader = SpeechSession(text, confirmed, { speechEngine(context) }, { owner.isActive && foreground() },
        { deadline = SystemClock.elapsedRealtime() + speechAllowance(it) }) { result.complete(it) }
    try {
        reader.start(context)
        while (withTimeoutOrNull(1_000L) { result.join(); true } != true) {
            if (SystemClock.elapsedRealtime() > deadline) return "Voice timed out. Continue with text."
        }
        return result.await()
    } finally { reader.stop() }
}

// A single confirmed answer. Serialize engine callbacks with Stop and lifecycle events.
private class SpeechSession(answer: String, private val confirmed: SpeechRecipients,
                            private val currentRecipients: () -> SpeechRecipients?, private val foreground: () -> Boolean,
                            private val speaking: (Int) -> Unit,
                            private val finished: (String?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val playback = SpeechPlayback(speechChunks(answer, TextToSpeech.getMaxSpeechInputLength()))
    private val requested = Locale.getDefault()
    private var engine: TextToSpeech? = null
    private var selected: String? = null
    private val unavailable = "No offline voice is available for ${requested.displayLanguage}. Check your Android text-to-speech settings."

    fun start(context: Context) {
        try {
            engine = TextToSpeech(context.applicationContext, { status ->
                // Initialization can fail synchronously, before the constructor returns.
                main.post {
                    if (engine != null) {
                        if (status == TextToSpeech.SUCCESS) advance(null) else finish(unavailable)
                    }
                }
            }, confirmed.preferred)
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
            // A default alone never proves the identity of the bound service.
            val current = tts.voice ?: return finish(unavailable)
            if (current.name != selected || !current.offline(availability)) return finish(unavailable)
            if (!foreground() || !confirmed.permits(currentRecipients(), tts.defaultEngine, tts.engines.map { it.name }))
                return finish("Voice engines changed or could not be verified. Continue with text.")
            @Suppress("DEPRECATION")
            val offline = android.os.Bundle().apply {
                putString(TextToSpeech.Engine.KEY_FEATURE_EMBEDDED_SYNTHESIS, "true")
            }
            speaking(text.length)
            if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, offline, playback.id) != TextToSpeech.SUCCESS) {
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
            main.post { if (engine != null && playback.id == utteranceId) finish("Playback interrupted. Continue with text.") }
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
