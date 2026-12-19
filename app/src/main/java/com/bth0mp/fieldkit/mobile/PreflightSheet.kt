package com.bth0mp.fieldkit.mobile

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
    var kits by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (kits) {
        KitDialog(chat, books, { kits = false }, open)
        return
    }
    val model = chat.active
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
        OutlinedButton({ kits = true }, Modifier.fillMaxWidth().padding(horizontal = 22.dp)) { Text("My kits") }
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
            PreflightContent(chat, model, groups, books.folders, close, open)
        }
    }
}

@Composable
private fun PreflightContent(chat: ChatModel, model: LocalModel?, groups: List<SampleGroup>,
                             folders: List<ZimFolder>, close: () -> Unit, open: (Page) -> Unit) {
    val app = chat.getApplication<android.app.Application>()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val copies = remember(groups) { groups.take(2).flatMap { it.sources } }
    var phrase by remember { mutableStateOf("") }
    var search by remember { mutableStateOf<SearchTrial?>(null) }
    var reply by remember { mutableStateOf<ReplyTrial?>(null) }
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var status by remember { mutableStateOf("") }
    var capacity by remember { mutableStateOf<Capacity?>(null) }
    var result by remember { mutableStateOf<ModelCheck?>(null) }
    var failures by remember { mutableStateOf<List<List<String>>?>(null) }
    val running = job != null
    // A check is cancelled when the app is paused, so the screen timeout must not end it.
    KeepScreenOn(running)
    fun size(bytes: Long) = Formatter.formatShortFileSize(app, bytes)

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) job?.cancel()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); job?.cancel() }
    }

    fun start(block: suspend () -> Unit) {
        if (job != null || lifecycle.currentState != Lifecycle.State.RESUMED) return
        val task = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                block()
            } catch (e: CancellationException) {
                status = "Check canceled · Results may be incomplete"
                throw e
            } catch (_: LinkageError) {
                status = "Required local engine unavailable."
            } catch (_: Exception) {
                status = "Couldn’t finish the check. Try again."
            } finally {
                job = null
            }
        }
        if (!task.isCompleted) job = task
    }

    fun runChecks() = start {
        result = null
        failures = null
        capacity = null
        reply = null
        search = null
        status = "Checking this phone…"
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
        status = if (failures.orEmpty().any { it.isNotEmpty() } || result != ModelCheck.Verified ||
            folders.any { it.unavailable || it.truncated } || copies.isEmpty())
            "Check complete · Review the items above" else "File checks passed · Try a reply and search next"
    }

    fun testReply() = start {
        reply = null
        result = null
        status = "Checking the model and running a short prompt…"
        chat.refresh()
        capacity = chat.capacity
        val target = model?.takeIf { it == chat.active && chat.present(it) }
        reply = tryReply(target, target?.let(chat::fit) ?: Fit("Missing", false), chat.transferIdle, chat::measure)
        if (reply is ReplyTrial.Output) result = ModelCheck.Verified
        status = "Review the local reply test above"
    }

    fun testSearch() = start {
        val query = phrase
        search = null
        status = "Searching private copies…"
        search = withContext(Dispatchers.IO) { trySearch(copies, query) { ensureActive() } }
        status = "Review the search test above"
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 16.dp)) {
        Text("Offline readiness", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("Connections stay unchanged. File checks can take minutes and linked providers may use a network.",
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
            if (model != null && model.isGgufChat()) {
                Text("$CHECK_QUESTION\nUp to 48 tokens. Updates Test on this phone without using your chats or library.",
                    color = Quiet, fontSize = 14.sp)
                OutlinedButton(::testReply, enabled = !running, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Test local reply")
                }
                when (val trial = reply) {
                    null -> Text("Reply not tested here", color = Quiet)
                    ReplyTrial.Missing -> Text("Select an installed model first.")
                    ReplyTrial.Unsupported -> Text("The local test engine isn’t available on this phone.")
                    ReplyTrial.Memory -> Text("Not enough memory. Close other apps or choose a smaller model.")
                    ReplyTrial.Busy -> Text("Finish the current task or download and retry.")
                    ReplyTrial.Failed -> Text("No verified reply. Run file checks and retry.")
                    is ReplyTrial.Output -> {
                        Text("Local output · Check the answer yourself", color = Violet)
                        Text(trial.result.answer)
                        Text(trial.result.label, color = Quiet, fontSize = 14.sp)
                    }
                }
            } else if (model != null) Text("Reply test needs a catalog GGUF. Try this model in Chats instead.")
            if (result == ModelCheck.Verified || model != null && !model.isGgufChat())
                TextButton(onClick = { open(Page.Chats) }) { Text("Open Chats") }
            else TextButton(onClick = { open(Page.Models) }) { Text("Open Models") }

            Section("Library")
            if (copies.isEmpty()) Text("Import text or copy a ZIM to test private search. Test linked files separately in Library.")
            else {
                Text("Search up to five imported text files and the first copied ZIM’s titles (first 30,000 entries). Reopen the first match. No linked providers.",
                    color = Quiet, fontSize = 14.sp)
                OutlinedTextField(phrase, { value ->
                    if (job == null && value.length <= 64) {
                        phrase = value
                        if (search != null) status = ""
                        search = null
                    }
                }, label = { Text("Known phrase · 64 max") }, singleLine = true, enabled = !running,
                    modifier = Modifier.fillMaxWidth())
                OutlinedButton(::testSearch, enabled = !running && phrase.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Search and reopen")
                }
                when (val trial = search) {
                    null -> Text("Source not tested here", color = Quiet)
                    SearchTrial.Empty -> Text("No private copies to test.")
                    SearchTrial.NoHit -> Text("No match in this sample. Try another phrase or search Library.")
                    SearchTrial.Unreadable -> Text("Search incomplete. Check imported files in Library.")
                    SearchTrial.Changed -> Text("Match found, but the source changed. Try again.")
                    SearchTrial.CannotOpen -> Text("Match found, but the original couldn’t be reopened. Check Library.")
                    is SearchTrial.Opened -> {
                        Text("Match found · Original reopened and verified", color = Violet)
                        Text(trial.book, fontWeight = FontWeight.SemiBold)
                        Text(trial.sample, fontSize = 14.sp)
                    }
                }
            }
            Section("File checks")
            Text("Linked storage may need a network. File checks read linked files too.", color = Quiet, fontSize = 14.sp)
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
                Text(if (running) "Cancel check" else "Run file checks")
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(color = Rule)
    Text(title, color = Violet, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp))
}
