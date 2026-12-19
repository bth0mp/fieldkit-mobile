package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*

// Survives rotation without putting prompts, replies or excerpts into saved state.
internal class KitConversation {
    var question by mutableStateOf("")
    var passage by mutableStateOf<Passage?>(null)
    var turns by mutableStateOf(emptyList<Turn>())
    // The last reply when it stopped at the output limit or for repetition. Shown, never used as the previous turn.
    var cut by mutableStateOf<Turn?>(null)
    private var owner: FieldKit? = null
    fun bind(kit: FieldKit) {
        val old = owner
        if (old == null || old.name != kit.name || old.modelSha != kit.modelSha || old.selection != kit.selection || old.phrase != kit.phrase) clear()
        val link = passage?.links?.singleOrNull()
        if (link == null || kit.results[link.key]?.link != link) {
            passage = null
            turns = emptyList()
            cut = null
        }
        owner = kit
    }
    fun clear() { owner = null; question = ""; passage = null; turns = emptyList(); cut = null }
}

internal class KitWork(private val scope: CoroutineScope) {
    private var task by mutableStateOf<Job?>(null)
    val busy get() = task != null
    var message by mutableStateOf("")
    fun stop() { task?.cancel() }
    fun run(label: String, action: suspend () -> Unit) {
        if (busy) return
        message = label
        task = scope.launch(start = CoroutineStart.LAZY) {
            try { action(); if (message == label) message = "" }
            catch (e: CancellationException) { message = "Stopped. Retry when ready."; throw e }
            catch (_: Exception) { message = "Couldn’t finish. Check storage and access, then reopen the kit or retry." }
            finally { task = null }
        }
        task?.start()
    }
}

@Composable
internal fun KitDialog(chat: ChatModel, books: LibraryModel, close: () -> Unit, open: (Page) -> Unit) {
    val root = chat.getApplication<android.app.Application>().noBackupFilesDir
    val store = remember { KitStore(root) }
    val files = remember(books.files) { books.sources().take(books.files.size) }
    val scope = rememberCoroutineScope()
    val work = remember { KitWork(scope) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) work.stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var kits by remember { mutableStateOf<List<FieldKit>?>(null) }
    var damaged by remember { mutableStateOf(emptyList<java.io.File>()) }
    var discardFile by remember { mutableStateOf<java.io.File?>(null) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val session = books.kitConversation
    var question by session::question
    var discard by remember { mutableStateOf(false) }
    var switch by remember { mutableStateOf<FieldKit?>(null) }
    var remove by remember { mutableStateOf<FieldKit?>(null) }
    fun reload() = work.run("Reading kits…") {
        chat.refresh()
        val scan = withContext(Dispatchers.IO) { store.scan() }
        kits = scan.kits
        damaged = scan.damaged
        if (kits.orEmpty().none { it.name == selected }) selected = null
    }
    LaunchedEffect(Unit) { reload() }
    fun leave() {
        work.message = ""
        when {
            editing -> editing = false
            selected != null -> { session.clear(); selected = null }
            else -> close()
        }
    }
    fun back() {
        if (work.busy) work.stop()
        else if (editing || question.isNotEmpty()) discard = true else leave()
    }
    val kit = kits?.singleOrNull { it.name == selected }
    Dialog(::back, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = Panel) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    TextButton(::back) { Text(if (work.busy) "Stop" else "Back") }
                    Text(if (editing) "Save kit" else kit?.name ?: "My kits", Modifier.weight(1f).padding(12.dp),
                        style = MaterialTheme.typography.titleLarge, maxLines = 2)
                }
                if (work.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (work.message.isNotEmpty()) Text(work.message, color = Violet)
                when {
                    kits == null -> if (!work.busy) Button(::reload) { Text("Retry") }
                    editing -> KitEditor(kit, kits.orEmpty(), chat, files, work) { next ->
                        withContext(Dispatchers.IO) { store.save(next, kit) }
                        kits = kits.orEmpty().filterNot { it.name == next.name } + next
                        editing = false; selected = null
                    }
                    kit != null -> key(kit.name) {
                        KitRehearsal(kit, chat, files, work, session, { session.clear(); open(it) },
                            edit = { session.clear(); editing = true }, save = { next ->
                                withContext(Dispatchers.IO) { store.save(next, kit) }
                                kits = kits.orEmpty().map { if (it == kit) next else it }
                            })
                    }
                    else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            Text("Separate local sessions. Your Home drafts, chats and project files stay as they are.")
                            Button({ editing = true }, enabled = !work.busy && kits.orEmpty().size < 32) { Text("New kit") }
                            if (kits.orEmpty().size >= 32) Text("32 kits saved. Remove one to add another.")
                        }
                        items(kits.orEmpty(), key = { it.name }) { entry ->
                            HorizontalDivider(color = Rule)
                            Text(entry.name, style = MaterialTheme.typography.titleMedium)
                            val shared = kits.orEmpty().count { it.modelSha == entry.modelSha }
                            Text("${entry.model?.name ?: "Model unavailable"} · $shared kit(s) · ${entry.names.size} guides")
                            if (entry.model !in chat.installed) Text("Repair model in Models")
                            entry.names.forEach { (key, name) -> if (entry.source(key, files) == null) Text("Restore $name in Library") }
                            Row {
                                TextButton({
                                    if (chat.draft.isNotEmpty() || chat.source != null || HomeMode.entries.any(books.home::occupied) ||
                                        books.recovery.pending.isNotEmpty()) switch = entry else selected = entry.name
                                }, enabled = !work.busy) { Text("Use kit") }
                                TextButton({ remove = entry }, enabled = !work.busy) { Text("Remove") }
                            }
                        }
                        if (damaged.isNotEmpty()) item {
                            HorizontalDivider(color = Rule)
                            Text("${damaged.size} saved kit file(s) can’t be read. Other kits are unaffected.", color = Violet)
                            damaged.forEach { file -> TextButton({ discardFile = file }, enabled = !work.busy) { Text("Remove damaged kit file") } }
                        }
                        item {
                            HorizontalDivider(color = Rule)
                            Text("Preparation", style = MaterialTheme.typography.titleMedium)
                            Text("Only private TXT, Markdown and ZIM copies. Index ZIM article text in Library. Index size varies; keep more than 150 MB free.")
                            TextButton({ open(Page.Library) }, enabled = !books.busy) { Text("Import or index in Library") }
                            PendingIndexes(books, open)
                            Text("Optional GGUF downloads · no download needed if installed")
                            ggufChat.filterNot { it in chat.installed }.forEach { Text("${it.name} · ${chat.capacity.downloadLabel(it)}") }
                            TextButton({ open(Page.Models) }) { Text("Models · import or review download queue in Offline setup") }
                        }
                    }
                }
            }
        }
        if (discard) KitConfirm("Discard unsaved ${if (editing) "kit changes" else "question"}?", "Discard", { discard = false }) {
            discard = false; leave()
        }
        switch?.let { entry -> KitConfirm("Open ${entry.name} separately? Your unsent work stays in place and won’t be used.",
            "Use kit", { switch = null }) { selected = entry.name; switch = null } }
        discardFile?.let { file -> KitConfirm("Remove a kit file that cannot be read? Other kits and models stay.", "Remove", { discardFile = null }) {
            discardFile = null
            work.run("Removing damaged kit…") {
                withContext(Dispatchers.IO) { store.removeDamaged(file) }
                val scan = withContext(Dispatchers.IO) { store.scan() }
                kits = scan.kits
                damaged = scan.damaged
            }
        } }
        remove?.let { entry -> KitConfirm("Remove ${entry.name} and its checks? Models, guides and indexes stay.",
            "Remove", { remove = null }) {
            remove = null
            work.run("Removing reference…") {
                withContext(Dispatchers.IO) { store.remove(entry) }
                kits = kits.orEmpty() - entry
            }
        } }
    }
}

@Composable
private fun KitConfirm(text: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(confirm) { Text(action) } }, dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable
private fun ColumnScope.KitEditor(old: FieldKit?, kits: List<FieldKit>, chat: ChatModel, files: List<ShelfSource>,
                                  work: KitWork, save: suspend (FieldKit) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var phrase by rememberSaveable { mutableStateOf(old?.phrase.orEmpty()) }
    var sha by rememberSaveable { mutableStateOf(old?.modelSha) }
    var keys by rememberSaveable { mutableStateOf(ArrayList(old?.names?.keys.orEmpty())) }
    var reviewed by remember { mutableStateOf<FieldKit?>(null) }
    val choices = chat.installed.filter { it.isGgufChat() }
    val model = choices.singleOrNull { it.sha == sha }
    val selected = files.filter { it.projectKey in keys }
    val duplicate = old == null && kits.any { it.name == name.trim() }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(name, { if (it.length <= 40) name = it }, enabled = old == null && !work.busy,
                singleLine = true, label = { Text("Kit name") })
            if (duplicate) Text("Choose another name.")
            OutlinedTextField(phrase, { if (it.length <= 64) phrase = it }, enabled = !work.busy,
                singleLine = true, label = { Text("Known phrase in guide bodies") })
            Text("Use an installed GGUF chat model. No new model or guide storage; only private references, phrase and check status.")
            if (choices.isEmpty()) Text("Back → Models to import or download a GGUF chat model first.")
        }
        items(choices) { choice ->
            val fit = chat.fit(choice)
            val shared = kits.count { it != old && it.modelSha == choice.sha }
            FilterChip(sha == choice.sha, { sha = choice.sha }, enabled = !work.busy && fit.allowed,
                label = { Text("${choice.name} · ${choice.label} · ${fit.status} · $shared other kits") })
        }
        item {
            Text("Choose up to $PROJECT_FILE_LIMIT private guides. ZIM body search needs an index.")
            if (files.isEmpty()) Text("Back → Library to add private copies first.")
            if (selected.size != keys.size) TextButton({ keys = ArrayList(selected.map { it.projectKey }) }) {
                Text("Drop missing references: ${old?.names?.filterKeys { it in keys && old.source(it, files) == null }?.values?.joinToString()}")
            }
        }
        items(files, key = { it.identity }) { file ->
            val key = file.projectKey
            val shared = kits.count { it != old && key in it.names }
            FilterChip(key in keys, { keys = ArrayList(if (key in keys) keys - key else keys + key) },
                enabled = !work.busy && (key in keys || keys.size < PROJECT_FILE_LIMIT),
                label = { Text("${file.name} · $shared other kits") })
        }
        item {
            Button({
                work.run("Verifying model and guides…") {
                    reviewed = withContext(Dispatchers.IO) {
                        val root = chat.getApplication<android.app.Application>().noBackupFilesDir
                        if (model == null || checkModel(root, model) { ensureActive() } != ModelCheck.Verified) null
                        else fieldKit(name, model, selected, phrase) { ensureActive() }
                    }
                    if (reviewed == null) work.message = "Model failed verification. Replace it in Models."
                }
            }, enabled = !work.busy && name.isNotBlank() && phrase.isNotBlank() && !duplicate &&
                model != null && chat.fit(model).allowed && selected.isNotEmpty() && selected.size == keys.size) { Text("Review kit") }
        }
    }
    reviewed?.let { next ->
        val versions = next.names.entries.joinToString("\n") { (key, label) ->
            val version = next.selection.versions.getValue(key)
            val prior = old?.selection?.versions?.get(key)
            val change = if (prior != null && prior != version) "Changed: " else ""
            "$change$label · ${version.take(12)}"
        }
        KitConfirm("Save ${next.name} with ${next.model?.name} · ${next.modelSha.take(12)}?\n$versions\n" +
            "Phrase: ${next.phrase}\nThis replaces prior checks. No transfers.", "Save kit", { reviewed = null }) {
            reviewed = null
            work.run("Saving approved references…") {
                val changed = withContext(Dispatchers.IO) { next.repairs(files) { ensureActive() } }
                if (changed.isEmpty()) save(next) else work.message = "Review changed guides: ${changed.joinToString()}"
            }
        }
    }
}
