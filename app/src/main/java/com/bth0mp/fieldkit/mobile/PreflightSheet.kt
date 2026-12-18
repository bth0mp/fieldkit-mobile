package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private data class SampleGroup(val label: String, val sources: List<ShelfSource>, val action: String = "Check or reimport")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreflightSheet(chat: ChatModel, books: LibraryModel, close: () -> Unit, open: (Page) -> Unit) {
    val model = chat.active
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
        // A changed selection or shelf invalidates both the report and the running job.
        key(model, books.files, books.linked) {
            val groups = remember {
                // LibraryModel.sources returns private imports first, then persisted links.
                val sources = books.sources()
                val imports = sources.take(books.files.size)
                listOf(SampleGroup("Imported text", imports.filter { it.text != null }),
                    SampleGroup("Copied ZIM", imports.filter { it.archive != null }),
                    SampleGroup("Linked ZIM", sources.drop(books.files.size), "Link again from local storage"))
            }
            PreflightContent(chat.getApplication(), model, groups, books.folders, close, open)
        }
    }
}

@Composable
private fun PreflightContent(app: Application, model: LocalModel?, groups: List<SampleGroup>,
                             folders: List<ZimFolder>, close: () -> Unit, open: (Page) -> Unit) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var capacity by remember { mutableStateOf<Capacity?>(null) }
    var result by remember { mutableStateOf<ModelCheck?>(null) }
    var failures by remember { mutableStateOf<List<List<String>>?>(null) }
    val running = job != null
    fun size(bytes: Long) = Formatter.formatShortFileSize(app, bytes)

    fun runChecks() {
        if (job != null) return
        result = null
        failures = null
        capacity = null
        status = "Checking this phone…"
        job = scope.launch {
            try {
                capacity = withContext(Dispatchers.IO) { app.capacity() }
                failures = withContext(Dispatchers.IO) {
                    groups.map { group ->
                        group.sources.mapIndexedNotNull { index, source ->
                            ensureActive()
                            status = "${group.label} · ${index + 1} of ${group.sources.size}"
                            if (readableSample(source) { ensureActive() }) null else source.name
                        }
                    }
                }
                if (model != null) {
                    status = "Checking model size…"
                    result = withContext(Dispatchers.IO) {
                        var last = -1
                        checkModel(app.noBackupFilesDir, model) { bytes ->
                            ensureActive()
                            val percent = (bytes * 100 / model.size).toInt()
                            if (percent != last) {
                                last = percent
                                status = "Checking SHA-256 · $percent%"
                            }
                        }
                    }
                }
                status = if (failures.orEmpty().any { it.isNotEmpty() } || result != ModelCheck.Verified)
                    "Check complete · Review the items above" else "File checks passed · Try a chat next"
            } catch (e: CancellationException) {
                status = "Check canceled · Results may be incomplete"
                throw e
            } catch (_: Exception) {
                status = "Couldn’t finish the check. Try again."
            } finally {
                job = null
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 16.dp)) {
        Text("Offline readiness", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Read local files without changing connections. Large models can take a few minutes.",
                Modifier.padding(top = 8.dp), color = Quiet, fontSize = 14.sp)
            Section("Chat model")
            if (model == null) Text("Choose a saved model or download one before leaving Wi-Fi.")
            else {
                Text("${model.name} · ${size(model.size)} expected")
                Text(when (result) {
                    null -> "File size and SHA-256 not yet verified"
                    ModelCheck.Verified -> "File size and SHA-256 match"
                    ModelCheck.WrongLength -> "File size differs. Download a fresh copy."
                    ModelCheck.Mismatch -> "SHA-256 failed. Replace this file before using it."
                    ModelCheck.Unavailable -> "Can’t read this file. Choose another model or download it again."
                }, color = if (result == ModelCheck.Verified) Violet else LocalContentColor.current)
            }
            Text("This check doesn’t run the model. Send a short message in Chats to confirm it can reply on this phone.",
                color = Quiet, fontSize = 14.sp)
            if (result == ModelCheck.Verified) TextButton(onClick = { open(Page.Chats) }) { Text("Open Chats") }
            else TextButton(onClick = { open(Page.Models) }) { Text("Open Models") }

            Section("Library")
            if (folders.any { it.unavailable }) Text("ZIM folder unavailable. Check Library.", color = MaterialTheme.colorScheme.error)
            if (folders.any { it.truncated }) Text("Only the first 256 archives per folder are checked.", color = Quiet)
            groups.forEachIndexed { index, group ->
                val total = group.sources.size
                val missed = failures?.get(index)
                Text(group.label + " · " + when {
                    total == 0 -> "None added"
                    missed == null -> "$total not yet checked"
                    else -> "${total - missed.size} of $total readable"
                })
                if (!missed.isNullOrEmpty()) {
                    Text("${group.action}: ${missed.take(3).joinToString()}" + if (missed.size > 3) "…" else "",
                        color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                }
            }
            Text("Checks one article per ZIM, not the whole archive. Keep linked files on this phone and open key articles before you leave.",
                color = Quiet, fontSize = 14.sp)
            TextButton(onClick = { open(Page.Library) }) { Text("Open Library") }

            Section("This phone")
            val phone = capacity
            if (phone == null) Text("Run the check for current RAM and free storage.", color = Quiet)
            else {
                Text("${size(phone.available)} of ${size(phone.total)} RAM available · ${size(phone.disk)} storage free")
                if (phone.low) Text("Memory is low. Close other apps or choose a smaller model.")
                else if (model != null) Text("Estimated fit · ${phone.fit(model, installed = true).status}", color = Quiet)
            }
            Spacer(Modifier.height(6.dp))
        }
        HorizontalDivider(color = Rule)
        if (status.isNotEmpty()) Text(status, Modifier.padding(vertical = 8.dp), color = Violet, fontSize = 14.sp)
        if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = close) { Text("Close") }
            Button(onClick = { if (running) job?.cancel() else runChecks() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(if (running) "Cancel check" else if (status.isEmpty()) "Run checks" else "Check again")
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(color = Rule)
    Text(title, color = Violet, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp))
}
