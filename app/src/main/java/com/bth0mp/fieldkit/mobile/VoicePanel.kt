package com.bth0mp.fieldkit.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

private const val RECORD = Manifest.permission.RECORD_AUDIO

// Owned by the dialog, not the activity or ViewModel. No permission or resume callback starts work.
private class VoiceRun(val vm: ChatModel, val context: Context) {
    val turns = VoiceTurns()
    val finish = AtomicBoolean()
    val engine = speechEngine(context)
    private val thread = vm.thread.id
    private val model = vm.active
    var conversation by mutableStateOf(false)
    var aloud by mutableStateOf(false)
    var status by mutableStateOf("")
    var answer by mutableStateOf("")
    var job by mutableStateOf<Job?>(null)
        private set
    private var review: CompletableDeferred<Unit>? = null
    private var clipPaused = false
    val allowed get() = ContextCompat.checkSelfPermission(context, RECORD) == PackageManager.PERMISSION_GRANTED
    val blocked get() = when {
        vm.temporary || vm.reviewing || vm.thread.id != thread -> "Chat changed. End this session."
        !conversation -> null
        model == null || model != vm.active -> "Choose a local chat model in Chats first."
        vm.source != null -> "Detach the passage first, or dictate into your draft instead."
        vm.draft.isNotEmpty() -> "Your draft is in Chats. Send or edit it there before starting another turn."
        else -> null
    }

    fun interrupt(message: String) {
        turns.interrupt()
        job?.cancel()
        status = message
    }

    fun send(id: Long) {
        if (turns.confirm(id)) review?.complete(Unit)
    }

    fun start(scope: CoroutineScope, foreground: () -> Boolean, dismiss: () -> Unit) {
        if (job != null || !foreground() || !allowed || blocked != null || !vm.engineIdle) return
        val focus = VoiceFocus(context) { interrupt("Audio interrupted. Tap Start to try again.") }
        status = ""
        job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            try {
                if (!focus.acquire()) { status = "Audio unavailable. Close other audio apps or type instead."; return@launch }
                do {
                    ensureActive()
                    if (!foreground() || !allowed || !vm.engineIdle || thread != vm.thread.id || blocked != null) break
                    vm.refresh()
                    val fit = vm.fit(voiceModel)
                    if (!fit.allowed) { status = fit.status; break }
                    val id = turns.listen() ?: break
                    val before = vm.draft
                    answer = ""
                    val words = record(id, foreground)
                    ensureActive()
                    val draft = mergeDictation(before, words)
                    if (draft == null) {
                        status = if (words.isBlank()) "No clear speech. Try again closer to the microphone."
                            else "That exceeds 1,500 characters. Your draft is unchanged."
                        break
                    }
                    val eligible = foreground() && allowed && thread == vm.thread.id && before == vm.draft && blocked == null
                    val next = turns.transcript(id, eligible, sendsAutomatically(clipPaused, words)) ?: break
                    vm.draft = draft
                    if (!conversation) { dismiss(); break }
                    if (next == VoiceStep.Review) {
                        val gate = CompletableDeferred<Unit>()
                        review = gate
                        gate.await()
                        review = null
                    }
                    ensureActive()
                    if (!foreground() || !allowed || turns.ticket != id || vm.active != model) break
                    val index = vm.thread.turns.size
                    val pending = vm.voiceReply(thread, draft, turns, id)
                    if (pending == null) { status = "Couldn’t start local chat. Draft kept."; break }
                    try { pending.join() } finally { vm.stopVoiceReply(pending) }
                    ensureActive()
                    val turn = vm.thread.turns.getOrNull(index)
                    if (!foreground() || thread != vm.thread.id || turn == null || turn.question != draft ||
                        pending.isCancelled || !turns.reply(id)) break
                    answer = turn.answer
                    val error = if (aloud) speakOffline(context, engine, answer, foreground) else null
                    if (error != null) { status = error; aloud = false }
                    if (!turns.done(id, completed = error == null && aloud)) break
                    delay(500) // Keep the microphone closed through the playback tail.
                } while (handsFreeContinues(turns.automatic, aloud, turns.sentInRow))
                if (turns.automatic && aloud && turns.sentInRow >= HANDS_FREE_TURNS) {
                    status = "Hands-free stopped after $HANDS_FREE_TURNS turns. Tap Start to continue."
                }
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { status = "Offline voice isn’t available on this phone." }
            catch (_: Exception) {
                status = if (turns.step == VoiceStep.Recording) "Can’t access the microphone. Check permissions or close other audio apps."
                    else "Couldn’t finish this turn. Check the local models and free memory."
            } finally {
                focus.release()
                review = null
                turns.interrupt()
                job = null
            }
        }
        job?.start()
    }

    private suspend fun record(id: Long, foreground: () -> Boolean): String {
        finish.set(false)
        vm.dictating = true
        val buffer = ShortArray(16000 * 30)
        try {
            val endpoint = if (turns.automatic) VoiceEndpoint() else null
            val count = withContext(Dispatchers.IO) { capture(context, buffer, finish, endpoint) }
            clipPaused = endpoint?.paused == true
            if (!foreground() || !turns.decode(id)) throw CancellationException()
            if (endpoint != null && !endpoint.hasSpeech) return ""
            val clip = buffer.copyOf(count)
            return try { if (audible(clip)) vm.transcribe(clip) else "" } finally { clip.fill(0) }
        } finally {
            buffer.fill(0)
            vm.dictating = false
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VoicePanel(vm: ChatModel, dismiss: () -> Unit) {
    if (vm.temporary) return
    val context = LocalContext.current
    val run = remember(vm.thread.id) { VoiceRun(vm, context) }
    val turns = run.turns
    fun end() { run.interrupt(""); turns.end(); dismiss() }
    Dialog(onDismissRequest = ::end) {
        val scope = rememberCoroutineScope()
        val foreground = voiceForeground { run.interrupt("Paused. Tap Start to record again.") }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            run.status = if (granted) "Microphone ready. Tap Start to record."
                else "Microphone denied. Allow access in Android settings or type in Chats."
        }
        val idle = turns.step == VoiceStep.Idle && run.job == null
        // A session pauses when the screen turns off, and nobody touches the screen while speaking or listening.
        KeepScreenOn(run.job != null)
        val muted = turns.step == VoiceStep.Muted
        val id = turns.ticket
        Surface(shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (run.conversation) "Voice session" else "Offline dictation", style = MaterialTheme.typography.titleLarge)
                Text(when (turns.step) {
                    VoiceStep.Recording -> "Recording · Finish to transcribe (30 s max)"
                    VoiceStep.Processing -> "Processing · Transcribing on this phone…"
                    VoiceStep.Review -> "Review transcript · End to edit in Chats"
                    VoiceStep.Thinking -> "Waiting for the local reply…"
                    VoiceStep.Speaking -> "Reading aloud · Microphone off"
                    VoiceStep.Muted -> "Muted · Unmute won’t start recording"
                    else -> if (!idle && turns.automatic) "Playback finished · Listening again shortly"
                        else if (!idle) "Stopping…" else if (run.conversation) "Microphone off · ${vm.active?.name ?: "No chat model"}"
                        else "Record up to 30 seconds in memory. Finish adds text to your draft without sending."
                })
                if (run.status.isNotBlank()) Text(run.status)
                if (idle) {
                    VoiceChoice("Detect the spoken language", vm.detectSpeech, true, vm::detectSpeech)
                    Text(if (vm.detectSpeech) "Any language the speech model knows. Transcribing takes about twice as long."
                        else "Expects ${java.util.Locale.getDefault().displayLanguage}, this phone’s language, or detects the language when the speech model does not know that one. Turn on to speak another language.")
                }
                if (idle && !run.conversation) TextButton({ run.conversation = true; run.status = "" }) { Text("Voice session") }
                if (run.conversation) Text("Voice sends directly to this chat and saves the exchange. It uses reply settings and instructions, plus recent exchanges when memory is on. No attachments or saved facts are added. Earlier replies may repeat facts. End to choose context in Chats.")
                if (idle && run.conversation) {
                    run.blocked?.let { Text(it) } ?: Column {
                        Text("Review before sending to this chat. Audio stays in memory.")
                        Text(run.engine?.let { "${it.disclosure} Read aloud shares each reply with one of the listed engines. Enable only if you trust them all. Offline voices only." }
                            ?: "No Android engine selected. Replies are text only.")
                        VoiceChoice("Read replies aloud", run.aloud, run.engine != null) {
                            run.aloud = it
                            if (!it) turns.automatic = false
                        }
                        VoiceChoice("Hands-free for this session", turns.automatic, run.aloud) { turns.automatic = it }
                        Text("Hands-free needs read aloud. It sends after a pause with at least two words, then listens again after playback. It stops after three turns in a row. A clip that reaches 30 seconds is shown for review.")
                    }
                }
                if (turns.automatic && !idle) Text("Hands-free · Automatic local send")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (idle && run.blocked == null) Button({
                        if (!run.allowed) permission.launch(RECORD) else run.start(scope, foreground, dismiss)
                    }, enabled = vm.engineIdle) { Text(if (turns.automatic) "Start hands-free" else "Start") }
                    if (turns.step == VoiceStep.Recording) Button({ run.finish.set(true) }) { Text("Finish") }
                    if (turns.step == VoiceStep.Review) Button({ run.send(id) }) { Text("Send locally") }
                    if (run.conversation) {
                        if (!idle && !muted) TextButton({ run.interrupt("Interrupted.") }) { Text("Interrupt") }
                        TextButton({ run.interrupt(""); turns.mute(!muted) }) { Text(if (muted) "Unmute" else "Mute") }
                    }
                    TextButton(::end) { Text(if (run.conversation) "End" else if (idle) "Cancel" else "Stop") }
                }
                if (turns.step == VoiceStep.Review) Text(vm.draft)
                if (vm.busy) Text(vm.pending)
                if (run.answer.isNotEmpty()) Text(run.answer)
            }
        }
    }
}

@Composable
private fun VoiceChoice(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, change, enabled = enabled)
        Text(label)
    }
}
