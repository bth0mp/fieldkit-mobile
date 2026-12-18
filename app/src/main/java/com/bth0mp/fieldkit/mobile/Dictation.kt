package com.bth0mp.fieldkit.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*

private const val RATE = 16000
private const val SECONDS = 30
private const val MIC = Manifest.permission.RECORD_AUDIO

internal fun audible(pcm: ShortArray) = pcm.size in RATE / 2..RATE * SECONDS &&
    pcm.any { kotlin.math.abs(it.toInt()) >= 120 }

internal fun mergeDictation(draft: String, text: String): String? {
    val words = text.trim().takeIf { it.isNotEmpty() } ?: return null
    val space = if (draft.isEmpty() || draft.last().isWhitespace()) "" else " "
    return (draft + space + words).takeIf { it.length <= 1500 }
}

// Keep ownership of the buffer in the caller so a cancelled dispatcher handoff can still wipe it.
private suspend fun capture(context: Context, samples: ShortArray, finish: AtomicBoolean): Int {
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
            if (n == 0) delay(20) else count += n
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
        AlertDialog(onDismissRequest = dismiss, title = { Text("Offline dictation") },
            text = { Text("In Models → Voice, download Whisper Tiny (${voiceModel.label}). Then tap the microphone here to dictate a draft without a connection.") },
            confirmButton = { TextButton({ vm.models = ModelTab.Voice; dismiss() }) { Text("Open Models") } },
            dismissButton = { TextButton(dismiss) { Text("Cancel") } })
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val finish = remember { AtomicBoolean() }
    var job by remember { mutableStateOf<Job?>(null) }
    var recording by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Record up to 30 seconds. Audio stays in memory on this phone. Review the text before sending.") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) "Microphone ready. Tap Start when you’re ready to speak."
            else "Microphone access is off. Allow it in Android settings to dictate, or type instead."
    }
    fun close() { job?.cancel(); dismiss() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && job != null) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); job?.cancel() }
    }
    fun start() {
        if (vm.dictating || vm.busy || vm.rendering || vm.downloading != null || lifecycle.currentState != Lifecycle.State.RESUMED) return
        if (ContextCompat.checkSelfPermission(context, MIC) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(MIC)
            return
        }
        vm.refresh()
        val fit = vm.fit(voiceModel)
        if (!fit.allowed) { status = fit.status; return }
        finish.set(false)
        val thread = vm.thread.id
        job = scope.launch {
            vm.dictating = true
            recording = true
            status = "Listening… Tap Finish when you’re done. Recording stops after 30 seconds."
            val buffer = ShortArray(RATE * SECONDS)
            try {
                val count = withContext(Dispatchers.IO) { capture(context, buffer, finish) }
                recording = false
                status = "Transcribing on this phone…"
                val clip = buffer.copyOf(count)
                val words = try { if (audible(clip)) vm.transcribe(clip) else "" } finally { clip.fill(0) }
                ensureActive()
                if (thread != vm.thread.id || lifecycle.currentState != Lifecycle.State.RESUMED) return@launch
                val draft = mergeDictation(vm.draft, words)
                when {
                    words.isBlank() -> status = "No clear speech detected. Try again closer to the microphone."
                    draft == null -> status = "That would exceed 1,500 characters. Your draft is unchanged. Try a shorter clip."
                    else -> { vm.draft = draft; dismiss() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { status = "Offline dictation isn’t available on this phone." }
            catch (_: Exception) {
                status = if (recording) "Can’t access the microphone. Check permissions or close other audio apps."
                    else "Couldn’t transcribe. Check free memory or download Whisper Tiny again."
            } finally {
                buffer.fill(0)
                recording = false
                vm.dictating = false
                job = null
            }
        }
    }
    AlertDialog(onDismissRequest = ::close, title = { Text("Offline dictation") }, text = { Text(status) },
        confirmButton = {
            if (recording) Button({ finish.set(true) }) { Text("Finish") }
            else if (job == null) Button(::start) { Text("Start") }
        },
        dismissButton = { TextButton(::close) { Text("Cancel") } })
}
