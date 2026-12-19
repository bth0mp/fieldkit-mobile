package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*

@Composable
internal fun WritingDialog(chat: ChatModel, request: WritingRequest, dismiss: () -> Unit, apply: (WritingEdit) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<WritingEdit?>(null) }
    var action by remember { mutableStateOf<WritingAction?>(null) }
    val choices = chat.installed.filter { it.isGgufChat() }
    var model by remember(choices) { mutableStateOf(chat.active?.takeIf { it in choices }
        ?: choices.firstOrNull { chat.fit(it).allowed } ?: choices.firstOrNull()) }
    val selected = model
    val policy = WritingPolicy(chat.options.battery, chat.saver)
    fun close() { task?.cancel(); dismiss() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) close() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); task?.cancel() }
    }
    fun start(choice: WritingAction) {
        if (selected == null || task != null || !chat.engineIdle || lifecycle.currentState != Lifecycle.State.RESUMED) return
        action = choice
        failure = null
        task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                preview = chat.suggestNote(selected, request, choice, policy)
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { failure = "Local engine unavailable on this phone." }
            catch (_: OutOfMemoryError) { failure = "Not enough memory. Try a smaller model." }
            catch (e: Exception) { failure = writingFailure(e) }
            finally { task = null }
        }
        task?.start()
    }
    val edit = preview
    val heading = if (task != null || edit != null) action?.label else null
    AlertDialog(onDismissRequest = ::close, title = { Text(heading ?: "Writing help") },
        text = {
            Column(Modifier.verticalScroll(key(task, edit) { rememberScrollState() }), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    !request.valid -> Text("Select up to $WRITING_LIMIT characters of valid text in the editor, then try again.")
                    selected == null -> Text("Save your work first. In Models → Text, download a GGUF chat model for offline writing help.")
                    edit != null -> {
                        Text("Original", color = Violet)
                        Text(request.original)
                        Text("Suggestion · ${selected.name}", color = Violet)
                        Text(edit.replacement)
                        Text("Check facts and omissions. Applying changes only the draft. Undo before typing or saving.", color = Quiet)
                    }
                    task != null -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Running ${selected.name} on this phone…")
                    }
                    else -> {
                        Text("On this phone only · no chat history", color = Quiet)
                        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Text("${selected.name} · ${chat.fit(selected).status}")
                        if (choices.size > 1) TextButton({ model = choices[(choices.indexOf(selected) + 1) % choices.size] }) {
                            Text("Next model")
                        }
                        if (!chat.engineIdle) Text("Wait for other model work to finish.")
                        Text(if (request.original == request.draft) "Whole draft" else "Selected text", color = Violet)
                        Text(request.original)
                        Text(policy.label, color = Quiet)
                        WritingAction.entries.forEach { choice ->
                            OutlinedButton({ start(choice) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                enabled = chat.engineIdle && chat.fit(selected).allowed) { Text(choice.label) }
                        }
                    }
                }
            }
        }, confirmButton = {
            if (edit != null) Button({ apply(edit); close() }) { Text("Apply to draft") }
        }, dismissButton = { TextButton(::close) { Text(if (task == null) "Cancel" else "Stop") } })
}
