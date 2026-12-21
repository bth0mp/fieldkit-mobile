package com.bth0mp.fieldkit.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

private const val RATE = 16000
private const val SECONDS = 30
private const val MIC = Manifest.permission.RECORD_AUDIO

internal fun audible(pcm: ShortArray) = pcm.size in RATE / 2..RATE * SECONDS &&
    pcm.any { kotlin.math.abs(it.toInt()) >= 120 }

// The speech model finds the language by going over the clip a second time. Naming the phone's language
// skips that. Android still reports a few languages by codes the model knows under another name.
internal fun dictationLanguage(detect: Boolean, phone: String): String {
    if (detect) return "auto"
    return when (val code = phone.lowercase()) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        "nb", "nn" -> "no"
        "fil" -> "tl"
        else -> if (code.length in 2..3 && code.all { it in 'a'..'z' }) code else "auto"
    }
}

internal fun mergeDictation(draft: String, text: String): String? {
    val words = text.trim().takeIf { it.isNotEmpty() } ?: return null
    val space = if (draft.isEmpty() || draft.last().isWhitespace()) "" else " "
    return (draft + space + words).takeIf { it.length <= 1500 }
}

// Keep ownership of the buffer in the caller so a cancelled dispatcher handoff can still wipe it.
internal suspend fun capture(context: Context, samples: ShortArray, finish: AtomicBoolean, endpoint: VoiceEndpoint?): Int {
    check(ContextCompat.checkSelfPermission(context, MIC) == PackageManager.PERMISSION_GRANTED)
    val channel = AudioFormat.CHANNEL_IN_MONO
    val format = AudioFormat.ENCODING_PCM_16BIT
    val bytes = AudioRecord.getMinBufferSize(RATE, channel, format)
    check(bytes > 0)
    val mic = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, channel, format, maxOf(bytes, RATE))
    try {
        check(mic.state == AudioRecord.STATE_INITIALIZED)
        currentCoroutineContext().ensureActive()
        mic.startRecording()
        check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
        val end = SystemClock.elapsedRealtime() + SECONDS * 1000L
        var count = 0
        while (!finish.get() && count < samples.size && SystemClock.elapsedRealtime() < end) {
            currentCoroutineContext().ensureActive()
            val n = mic.read(samples, count, minOf(1600, samples.size - count), AudioRecord.READ_NON_BLOCKING)
            check(n >= 0)
            if (n == 0) delay(20) else {
                count += n
                if (endpoint?.add(samples, count - n, n) == true) break
            }
        }
        return count
    } finally {
        try { if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) mic.stop() }
        finally { mic.release() }
    }
}

@Composable
internal fun DictationDialog(vm: ChatModel, dismiss: () -> Unit) {
    if (!vm.voiceReady) {
        AlertDialog(onDismissRequest = dismiss, title = { Text("Dictation and voice sessions") },
            text = { Text("In Models → Voice, download Whisper Tiny (${voiceModel.label}). Then tap the microphone to dictate a draft or start a voice session with a local chat model.") },
            confirmButton = { TextButton({ vm.models = ModelTab.Voice; dismiss() }) { Text("Open Models") } },
            dismissButton = { TextButton(dismiss) { Text("Cancel") } })
        return
    }
    VoicePanel(vm, dismiss)
}
