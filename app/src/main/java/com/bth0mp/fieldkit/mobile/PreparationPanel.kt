package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun PendingDownloads(vm: ChatModel, close: () -> Unit) {
    val queue = remember { PreparationQueue(vm.getApplication<android.app.Application>().noBackupFilesDir) }
    var items by remember { mutableStateOf(emptyList<LocalModel>()) }
    var failed by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf<LocalModel?>(null) }
    var approve by remember { mutableStateOf<DownloadPlan?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(retry, vm.downloading) {
        try {
            items = withContext(Dispatchers.IO) { queue.models() }
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (failed) TextButton({ retry++ }) { Text("Check storage and retry reading queue") }
    if (items.isEmpty()) return
    val plan = vm.capacity.plan(items, vm.savedHashes)
    Text("Preparation queue · paused", color = Violet)
    Text("Nothing restarts automatically. Forgetting a request keeps its bytes. Discard partial files separately in Models.")
    items.forEach { model ->
        Text("${model.name} · ${if (vm.present(model)) "Saved" else vm.capacity.downloadLabel(model)}")
        TextButton({ forget = model }) { Text("Forget request") }
    }
    if (plan.files.isNotEmpty()) {
        if (!plan.ready) Text("Free space or close other apps. You can also select fewer models below.")
        Button({ approve = plan }, enabled = plan.ready && vm.transferIdle) { Text("Review remaining downloads") }
    }
    forget?.let { model ->
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("Forget ${model.name} request?") },
            confirmButton = { TextButton({
                forget = null
                scope.launch {
                    try { withContext(Dispatchers.IO) { queue.finish(model) }; retry++ }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }) { Text("Forget") } }, dismissButton = { TextButton({ forget = null }) { Text("Cancel") } })
    }
    approve?.let { reviewed ->
        AlertDialog(onDismissRequest = { approve = null }, title = { Text("Download from Hugging Face?") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Keep the app open: leaving it or locking the phone pauses the downloads. Only use trusted publishers. If resume isn't supported the entire file transfers again.")
                reviewed.files.forEach { Text("${it.repo}/${it.file}\n${it.revision} · ${it.label}", Modifier.padding(top = 10.dp)) }
                Text("${reviewed.bytes} bytes remaining if resumed. Includes any required visual encoder.")
            } }, confirmButton = { TextButton({
                vm.refresh()
                if (vm.capacity.plan(reviewed.files, vm.savedHashes) == reviewed) {
                    vm.downloadBatch(reviewed.files); close()
                } else approve = null
            }, enabled = vm.transferIdle && plan == reviewed) { Text("Download listed files") } },
            dismissButton = { TextButton({ approve = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun PendingIndexes(books: LibraryModel, open: (Page) -> Unit) {
    var entries by remember { mutableStateOf(emptyMap<String, String>()) }
    var forget by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(retry, books.busy) {
        try {
            entries = withContext(Dispatchers.IO) { books.preparation.indexes() }
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (failed) TextButton({ retry++ }) { Text("Check storage and reload index queue") }
    for ((identity, edition) in entries) {
        val file = books.files.singleOrNull { "copy:${it.name}" == identity }
        val linked = books.linked.singleOrNull { "link:${it.uri}" == identity }
        val label = file?.name ?: linked?.name ?: if (identity.startsWith("copy:")) identity.drop(5) else "Unavailable link"
        Text("Index request · $label · ${edition.take(10)}")
        if (file == null && linked == null) Text("Restore access in Library or forget this request.")
        else TextButton({
            open(Page.Library)
            if (file != null) books.open(file) else books.open(checkNotNull(linked))
        }, enabled = !books.busy) { Text(if (linked == null) "Review index in Library" else "Open linked file to review index") }
        TextButton({ forget = identity }, enabled = !books.busy) { Text("Forget index request") }
    }
    forget?.let { key ->
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("Forget request?") },
            text = { Text("Saved index progress remains in Library. Remove an outdated index there before rebuilding.") },
            confirmButton = { TextButton({
                forget = null
                scope.launch {
                    try { withContext(Dispatchers.IO) { books.preparation.forgetIndex(key) }; retry++ }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }) { Text("Forget") } }, dismissButton = { TextButton({ forget = null }) { Text("Cancel") } })
    }
}
