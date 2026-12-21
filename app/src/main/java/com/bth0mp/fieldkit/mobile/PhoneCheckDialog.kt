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
    val app = vm.getApplication<android.app.Application>()
    val pressureMessage = "Memory is tight. Try one cold run or a smaller model."
    DisposableEffect(lifecycle, model, vm.active) {
        val pressure = object : android.content.ComponentCallbacks2 {
            override fun onConfigurationChanged(config: android.content.res.Configuration) = Unit
            override fun onLowMemory() {
                task?.let { failure = pressureMessage; it.cancel() }
            }
            override fun onTrimMemory(level: Int) = onLowMemory()
        }
        app.registerComponentCallbacks(pressure)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) close()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            app.unregisterComponentCallbacks(pressure)
            task?.cancel()
        }
    }
    fun start(compare: Boolean) {
        if (task != null || !vm.transferIdle || lifecycle.currentState != Lifecycle.State.RESUMED) return
        failure = null
        task = scope.launch(start = CoroutineStart.LAZY) {
            try { vm.measure(model, compare) }
            catch (e: CancellationException) { throw e }
            catch (_: MemoryPressure) { failure = pressureMessage }
            catch (_: OutOfMemoryError) { failure = pressureMessage }
            catch (_: LinkageError) { failure = "The local engine isn’t available on this phone." }
            catch (_: Exception) {
                failure = "Couldn’t finish the check. Close other apps and retry. If it keeps failing, download the model again."
            } finally { task = null }
        }
        task?.start()
    }
    AlertDialog(onDismissRequest = ::close, title = { Text(model.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(CHECK_QUESTION, color = Violet)
            Text("Offline · greedy · 48 tokens max per run. No chat history, instructions from settings or saved chat.")
            if (task != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Verifying the file and running the test…")
            } else {
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (vm.downloading != null) Text("Wait for the download or import to finish. It would change the timing.", color = Quiet)
                Text("Compare one cold and two warm runs. Uses more battery. Only model weights stay loaded during this test.")
                if (vm.capacity.canCompare(model)) {
                    OutlinedButton({ start(true) }, enabled = vm.transferIdle) { Text("Compare 3 runs") }
                } else Text(pressureMessage, color = Quiet)
                if (result != null) {
                    Text("Last completed test", style = MaterialTheme.typography.labelLarge)
                    result.forEachIndexed { index, row ->
                        Text("${index + 1}. ${row.label}", color = Violet)
                        Text(row.answer)
                    }
                }
            }
            Text("Every run verifies the file. Cold includes loading; Android may cache files. RAM samples cover the whole app during output, not just the model.",
                color = Quiet, style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {
        if (task == null) Button({ start(false) }, enabled = vm.transferIdle) { Text("Run once") }
    }, dismissButton = { TextButton(::close) { Text(if (task == null) "Close" else "Stop") } })
}
