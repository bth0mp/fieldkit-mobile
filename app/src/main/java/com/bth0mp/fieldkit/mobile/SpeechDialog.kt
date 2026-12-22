package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

@Composable
internal fun SpeechDialog(answer: String, test: Boolean, dismiss: () -> Unit) {
    val context = LocalContext.current
    val engine = remember { speechEngine(context) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    fun stop() { job?.cancel(); dismiss() }
    AlertDialog(onDismissRequest = ::stop,
        title = { Text(if (test) "Offline voice test" else "Read this answer aloud?") },
        text = {
            val disclosure = when {
                engine == null -> "No Android voice engine selected. Choose one in Android settings or continue with text."
                test -> "${engine.disclosure}\nPlay shares this sample with one of the listed engines: “$answer”\nInstalled offline voices only."
                else -> "${engine.disclosure}\nPlay shares the answer with one of the listed engines. Only continue if you trust all of them. Installed offline voices only."
            }
            Text(disclosure + status?.let { "\n$it" }.orEmpty(), Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            val foreground = voiceForeground { if (job != null) stop() }
            // The screen timeout would pause the app, and that stops the reading. Held on this dialog's own window.
            KeepScreenOn(job != null)
            if (job == null && engine != null) TextButton({
                if (job != null || !foreground()) return@TextButton
                val focus = VoiceFocus(context, ::stop)
                if (!focus.acquire()) { status = "Audio unavailable. Continue with text."; return@TextButton }
                status = "Preparing or playing offline speech…"
                job = scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
                    try {
                        val error = speakOffline(context, engine, answer, foreground)
                        if (error != null) status = error
                        else if (test) status = "Sample finished. If you heard it, this voice is ready."
                        else dismiss()
                    } finally { job = null }
                }.also { it.invokeOnCompletion { focus.release() } }
                job?.start()
            }) { Text(if (test) "Play sample" else "Read aloud") }
        },
        dismissButton = { TextButton(::stop) { Text(if (job != null) "Stop" else "Text only") } })
}
