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
internal fun PhoneCheckDialog(vm: ChatModel, model: LocalModel, dismiss: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<Job?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    val result = vm.measurements[model.key]
    fun close() { task?.cancel(); dismiss() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); task?.cancel() }
    }
    fun start() {
        if (task != null || !vm.engineIdle || lifecycle.currentState != Lifecycle.State.RESUMED) return
        failure = null
        task = scope.launch {
            try { vm.measure(model) }
            catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { failure = "The local engine isn’t available on this phone." }
            catch (_: Exception) {
                failure = "Couldn’t finish the check. Close other apps and retry. If it keeps failing, download the model again."
            } finally { task = null }
        }
    }
    AlertDialog(onDismissRequest = ::close, title = { Text(model.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(CHECK_QUESTION, color = Violet)
            Text("A local test with up to 48 reply tokens. It won’t use your conversations, change your model or save a chat.")
            if (task != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Checking the file and running a short prompt…")
            } else {
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (result != null) {
                    Text("Last completed test", style = MaterialTheme.typography.labelLarge)
                    Text(result.label, color = Violet)
                    Text(result.answer)
                }
            }
            Text("Times include file verification and loading. A warm cache can speed up repeat runs. Check the answer separately.",
                color = Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {
        if (task == null) Button(::start, enabled = vm.engineIdle) { Text(if (result == null) "Run test" else "Test again") }
    }, dismissButton = { TextButton(::close) { Text(if (task == null) "Close" else "Stop") } })
}
