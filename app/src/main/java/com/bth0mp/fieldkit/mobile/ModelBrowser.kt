package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.*

private class LocalGguf : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
private fun ImportChooser(vm: ChatModel, close: () -> Unit) {
    var requested by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(LocalGguf()) { uri ->
        val model = ggufChat.singleOrNull { it.sha == requested }
        requested = null
        if (uri != null && model != null) {
            close()
            vm.importModel(model, uri)
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Import GGUF") }, text = {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            Text("Tap a model, then choose its exact file in Android to copy it into private storage. Use a local folder: other providers may go online. Keep Fieldkit open.")
            Text("Only use files you trust and have rights to use. Size and SHA-256 must match. Resume or discard paused downloads separately.", Modifier.padding(vertical = 8.dp))
            ggufChat.sortedBy { it.size }.forEach { model ->
                val fit = vm.fit(model)
                val blocked = when {
                    vm.present(model) -> "Already installed"
                    vm.capacity.savedBytes(model) > 0 -> "Download paused"
                    !fit.allowed -> fit.status
                    else -> null
                }
                TextButton(enabled = blocked == null && vm.engineIdle && requested == null, onClick = {
                    requested = model.sha
                    try { picker.launch(arrayOf("*/*")) }
                    catch (_: RuntimeException) {
                        requested = null
                        close()
                        vm.error = "Couldn’t open the Android file picker."
                    }
                }) { Text("${model.file}\n${model.label} · ${blocked ?: fit.status}") }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Cancel") } })
}

@Composable
fun ColumnScope.ModelBrowser(vm: ChatModel, images: () -> Unit, chat: () -> Unit) {
    var showImport by rememberSaveable { mutableStateOf(false) }
    if (showImport) ImportChooser(vm) { showImport = false }
    LaunchedEffect(vm.downloading, vm.rendering) {
        while (true) { vm.refresh(); kotlinx.coroutines.delay(15000) }
    }
    var setup by remember { mutableStateOf(false) }
    var terms by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var checkTarget by remember { mutableStateOf<LocalModel?>(null) }
    checkTarget?.let { model -> PhoneCheckDialog(vm, model) { checkTarget = null } }
    var download by remember { mutableStateOf<LocalModel?>(null) }
    var discard by remember { mutableStateOf<LocalModel?>(null) }
    var remove by remember { mutableStateOf<LocalModel?>(null) }
    val focus = LocalFocusManager.current
    val repo = vm.repo
    val repos = vm.repos
    fun reset() { vm.editSearch(""); focus.clearFocus() }
    fun choose(model: LocalModel) {
        val local = vm.installed.find { it.sha == model.sha }
        if (vm.busy || vm.rendering) { vm.error = "Wait for the current reply to finish."; return }
        if (model == voiceModel && vm.voiceReady) { reset(); chat(); return }
        if (model == pictureModel && vm.pictureReady) { images(); return }
        if (local != null) { vm.select(local); reset(); chat() }
        else download = model
    }
    val tab = vm.browserTab
    var ranking by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Ranking.Smart) }
    var filter by androidx.compose.runtime.saveable.rememberSaveable(tab) { mutableStateOf(BrowseFilter.All) }
    var guide by remember { mutableStateOf(false) }
    val query = vm.keywords.trim()
    val pick = vm.capacity.recommended(vm.savedHashes)
    val live = repos != null
    fun find() {
        focus.clearFocus()
        if (filter in listOf(BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Gguf, BrowseFilter.Light)) filter = BrowseFilter.All
        vm.findModels(order = ranking)
    }
    if (guide) ModelAdvice(vm.capacity, pick) { guide = false }
    fun back() { if (repo != null && !vm.searching) vm.repo = null else reset() }
    BackHandler(repos != null || vm.searching || vm.keywords.isNotEmpty()) { back() }
    Heading("Models") {
        if (vm.keywords.isNotEmpty() || live || vm.searching) TextButton(onClick = ::reset) { Text("Clear") }
        else TextButton(onClick = { vm.refresh(); setup = true }, enabled = vm.engineIdle) {
            Text("Offline setup")
        }
    }
    TabRow(selectedTabIndex = tab.ordinal, containerColor = Ink, contentColor = Violet) {
        for (type in ModelTab.entries) {
            Tab(selected = type == tab, onClick = {
                if (tab != type) { focus.clearFocus(); vm.showTab(type) }
            }, text = { Text(type.name) }, unselectedContentColor = Quiet)
        }
    }
    OutlinedTextField(vm.keywords, vm::editSearch,
        Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true,
        placeholder = { Text("Search ${tab.name.lowercase()} models", fontSize = 15.sp) },
        shape = RoundedCornerShape(17.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule, unfocusedContainerColor = Panel),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
        trailingIcon = { Action(Mark.Search, "Search Hugging Face", query.isNotEmpty() && !vm.searching) { find() } })
    if (repo == null) {
        DiscoveryControls(tab, ranking, filter, live || vm.searching, {
            if (ranking != it) {
                ranking = it
                if (live || vm.searching) vm.clearSearch()
            }
        }, { filter = it })
    }
    if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
    val transfer = vm.downloading
    if (transfer != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val status = transferStatus(vm.percent, vm.pausing)
            Text("${vm.progressLabel}${transfer.name}  ·  $status", Modifier.weight(1f), color = Violet)
            TextButton(onClick = { vm.cancelDownload() }, enabled = !vm.pausing) { Text(if (vm.importing) "Cancel" else "Pause") }
        }
        LinearProgressIndicator({ vm.percent / 100f }, Modifier.fillMaxWidth())
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(tab, query, repo, repos, ranking, filter) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(vertical = 12.dp)) {
        if (repo != null) {
            val hit = repos?.find { it.repo == repo }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Action(Mark.Back, "Back to results", !vm.searching) { back() }
                    RepoLink(repo, repo)
                }
                hit?.stats?.let { Text(it.caption(ranking), color = Quiet, fontSize = 13.sp) }
            }
            if (!vm.searching && vm.choices.isEmpty()) item { Text("No supported files. Try the GGUF catalog or a public LiteRT-LM file under 4 GB.", color = Quiet) }
            items(vm.choices) { model -> ModelRow(vm, model, model.file, { choose(model) }, test = { checkTarget = model }) }
        } else {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ guide = true }) { Text("Which model?") }
                    Spacer(Modifier.weight(1f))
                    if (live) TextButton({ vm.clearSearch() }) { Text("Back to catalog") }
                    else TextButton(::find, enabled = !vm.searching) {
                        Text(if (query.isBlank()) "Browse online ↗" else "Search online ↗")
                    }
                }
                val capacity = vm.capacity
                Text("${ramLabel(capacity.total)} RAM · ${ramLabel(capacity.available)} available · ${ramLabel(capacity.disk)} free storage",
                    color = Quiet, style = MaterialTheme.typography.bodySmall)
                if (!live && tab == ModelTab.Text && query.isEmpty() && filter == BrowseFilter.All) {
                    Text(pick?.let { "Recommended: ${it.name} · ~${ramLabel(it.memoryBudget(), true)} RAM" }
                        ?: "No clear fit right now. Check memory and storage.",
                        Modifier.padding(top = 5.dp), color = Violet, fontSize = 14.sp)
                }
                if (!live && tab == ModelTab.Text) {
                    TextButton({ vm.refresh(); showImport = true }, enabled = vm.engineIdle) { Text("Import GGUF") }
                }
                val source = when {
                    !live -> "Catalog · Hugging Face stats $snapshotDate"
                    safeRepo(query) -> "Direct lookup · check the publisher page"
                    else -> "Hugging Face · live results · ${ranking.label}"
                }
                Text(source, Modifier.padding(top = 5.dp), color = Quiet, style = MaterialTheme.typography.bodySmall)
            }
            if (!live && tab == ModelTab.Voice && query.isEmpty() && filter == BrowseFilter.All) item { SystemVoice() }
            val showVision = !live && tab == ModelTab.Image && visionFiles.any { it.matchesModel(query) } &&
                visionModel.accepts(filter, visionReady(vm.savedHashes), vm.photoFit)
            if (showVision) item(key = "photo-questions") { VisionCard(vm, ranking) }
            val shelf = if (live) emptyList() else when (tab) {
                ModelTab.Text -> vm.installed + vm.pausedModels.filterNot { it == pictureModel || it == voiceModel } + catalog
                ModelTab.Image -> listOf(pictureModel)
                ModelTab.Voice -> listOf(voiceModel)
            }.distinctBy { it.sha }.filter { it.matchesModel(query) && it.accepts(filter, vm.present(it), vm.fit(it)) }
            val (local, missing) = shelf.partition(vm::present)
            val (paused, options) = missing.partition { vm.capacity.savedBytes(it) > 0 }
            if (local.isNotEmpty()) item { Section("On this phone") }
            items(local.sortedByDescending { it == vm.active }.rankedFiles(ranking)) { model ->
                ModelRow(vm, model, model.name, { choose(model) }, { remove = model }, ranking, test = { checkTarget = model })
            }
            if (paused.isNotEmpty()) item {
                Section(if (transfer == null) "Paused downloads" else "Saved progress")
                if (transfer == null) Text("A download pauses when you leave the app or lock the phone. Tap a file to resume it.",
                    color = Quiet, fontSize = 14.sp)
            }
            items(paused.rankedFiles(ranking)) { model -> ModelRow(vm, model, model.name, { choose(model) }, { discard = model }, ranking) }
            if (options.isNotEmpty()) item { Section(if (tab == ModelTab.Image) "Image generation" else "Available to download") }
            val smart = options.sortedBy { model -> when {
                model == pick -> 0
                vm.fit(model).status == "Likely fits" -> 1
                vm.fit(model).allowed -> 2
                else -> 3
            } }
            items(smart.rankedFiles(ranking)) { model ->
                ModelRow(vm, model, model.name, { choose(model) }, order = ranking)
            }
            val links = (repos ?: exploreModels.filter { it.tab == tab && it.matches(query) })
                .filter { it.accepts(filter) }.ranked(ranking) { it.stats }
            if (links.isNotEmpty()) {
                item {
                    Section("Hugging Face")
                    Text(if (tab == ModelTab.Text) "Check files for size, RAM and compatibility."
                        else "Browse only · these models don’t run in this app.", color = Quiet, fontSize = 14.sp)
                }
                items(links) { hit ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        RepoLink(hit.repo, hit.repo.substringAfter('/'))
                        Text("${hit.repo.substringBefore('/')} · ${hit.task}" + if (hit.multi) " · Multilingual" else "",
                            color = Violet, fontSize = 13.sp)
                        hit.stats?.let { Text(it.caption(ranking), color = Quiet, fontSize = 13.sp) }
                        if (tab == ModelTab.Text) TextButton({ vm.findModels(hit.repo) }, enabled = !vm.searching) { Text("Check files") }
                    }
                    HorizontalDivider(color = Rule)
                }
            } else if (!showVision && shelf.isEmpty() && !vm.searching) item {
                Text(if (filter != BrowseFilter.All) "No matches for this filter."
                    else if (live) "No public results on Hugging Face." else "No local matches. Try a different name or search online.",
                    Modifier.padding(vertical = 16.dp), color = Quiet)
                if (filter != BrowseFilter.All) TextButton({ filter = BrowseFilter.All }) { Text("Clear filter") }
            }
        }
    }
    if (setup) SetupSheet(vm, { setup = false }, { terms = true })
    if (terms) {
        val licenses = remember { context.assets.open("image-terms.txt").bufferedReader().use { it.readText() } }
        AlertDialog(onDismissRequest = { terms = false }, title = { Text("Image model terms") },
            text = { Text(licenses, Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) },
            confirmButton = { TextButton(onClick = { terms = false }) { Text("Close") } })
    } else download?.let { model ->
        val saved = vm.capacity.savedBytes(model)
        val action = when (saved) { 0L -> "Download"; model.size -> "Verify"; else -> "Resume" }
        AlertDialog(onDismissRequest = { download = null }, title = { Text("$action ${model.label}?") },
            text = { Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                RepoLink(model.repo, model.repo)
                Text("${model.file}\n~${ramLabel(model.memoryBudget(), true)} RAM\n\n${model.profile()} · ${vm.fit(model).status}\n${model.advice()}")
                if (saved in 1 until model.size) Text("\n${vm.capacity.downloadLabel(model)}. If the server can’t resume, the full file will download again.")
                Text("\nKeep the app open until verification finishes. The screen stays on meanwhile. Leaving the app or locking the phone pauses the download.")
                Text("\nOnly use publishers you trust. A checksum verifies the transfer, not safety or compatibility.")
                if (model == pictureModel) {
                    Text("\nCreativeML Open RAIL-M and RAIL++-M use restrictions apply.")
                    TextButton(onClick = { terms = true }) { Text("Read both licenses") }
                }
            } },
            confirmButton = { TextButton(enabled = vm.fit(model).allowed, onClick = { vm.download(model); download = null; reset() }) { Text(action) } },
            dismissButton = { TextButton(onClick = { download = null }) { Text("Cancel") } })
    }
    discard?.let { model -> AlertDialog(onDismissRequest = { discard = null }, title = { Text("Discard ${model.name}?") },
        text = { Text("This deletes the partial file. The next download will start from zero.") },
        confirmButton = { TextButton(onClick = { vm.discardDownload(model); discard = null }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { discard = null }) { Text("Cancel") } }) }
    remove?.let { model -> AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove ${model.name}?") },
        text = { Text("Your saved chats will stay on this phone. The compiled cache for this model is removed with it.") },
        confirmButton = { TextButton(onClick = { vm.uninstall(model); remove = null }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }) }
    vm.meteredAsk?.let { ask ->
        AlertDialog(onDismissRequest = vm::cancelMetered, title = { Text("Mobile data") },
            text = { Text("This connection is metered, so it may cost money. ${meteredSizeLabel(ask.bytes)} still to download.") },
            confirmButton = { TextButton(onClick = vm::allowMetered) { Text("Download anyway") } },
            dismissButton = { TextButton(onClick = vm::cancelMetered) { Text("Cancel") } })
    }
}

@Composable
private fun Section(title: String) {
    Text(title, Modifier.padding(top = 12.dp, bottom = 12.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun RepoLink(repo: String, title: String) {
    val context = LocalContext.current
    val url = hubPage(repo)
    if (url == null) { Text(title); return }
    Text("$title ↗", Modifier.clickable(onClickLabel = "Open on Hugging Face") {
        try { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
        catch (_: Exception) { Toast.makeText(context, "No browser available.", Toast.LENGTH_SHORT).show() }
    }.padding(vertical = 7.dp), fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ModelRow(vm: ChatModel, model: LocalModel, title: String, choose: () -> Unit, remove: (() -> Unit)? = null,
                     order: Ranking = Ranking.Smart, test: (() -> Unit)? = null) {
    val local = vm.present(model)
    val fit = vm.fit(model)
    val enabled = vm.engineIdle
    val action = when {
        local && model == voiceModel -> "Chats"
        local -> if (model == pictureModel) "Create" else "Use"
        vm.capacity.savedBytes(model) == model.size -> "Verify"
        vm.capacity.savedBytes(model) > 0 -> "Resume"
        else -> "Download"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        RepoLink(model.repo, title)
        Text(model.profile(), color = Violet, fontSize = 13.sp)
        Text(model.advice(), color = Quiet, fontSize = 14.sp)
        Text("~${ramLabel(model.memoryBudget(), true)} RAM · ${model.repo.substringBefore('/')}", color = Quiet, fontSize = 13.sp)
        if (vm.repo == null) snapshots[model.repo]?.let { Text(it.caption(order), color = Quiet, fontSize = 13.sp) }
        if (remove != null && !local) Text(model.file, color = Quiet, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val cache = if (local) vm.cacheBytes(model) else 0L
            val size = if (local) model.label + if (cache > 0) " + ${megabyteLabel(cache)} cache" else ""
                else vm.capacity.downloadLabel(model)
            Text("$size · ${fit.status}" + if (model == vm.active) " · In use" else "", Modifier.weight(1f),
                fontSize = 13.sp, color = if (fit.allowed) Quiet else MaterialTheme.colorScheme.error)
            TextButton(choose, enabled = enabled && (local || fit.allowed)) { Text(action) }
            if (remove != null) Action(Mark.Close, if (local) "Remove ${model.name}" else "Discard ${model.name}", enabled, remove)
        }
        if (test != null && local && model.isGgufChat()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val cold = vm.measurements[model.key]?.firstOrNull()
                Text(cold?.let { "Cold · First text: ${it.firstMs} ms" } ?: "Check response time offline", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = Quiet)
                TextButton(test, enabled = enabled && model.canMeasure(local, fit)) { Text("Test on this phone") }
            }
        }
    }
    HorizontalDivider(color = Rule)
}

@Composable
private fun SystemVoice() {
    val context = LocalContext.current
    var testing by remember { mutableStateOf(false) }
    if (testing) SpeechDialog("This is Fieldkit’s offline voice test.", true) { testing = false }
    Section("Read aloud")
    TextButton({ testing = true }) { Text("Test offline voice") }
    Text("Read aloud uses your Android voice engine. Install an offline voice for your language, then tap Read aloud under an answer.",
        color = Quiet, fontSize = 14.sp)
    TextButton({
        try { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
        catch (_: Exception) {
            Toast.makeText(context, "Open Text-to-speech in Android settings to install a voice.", Toast.LENGTH_LONG).show()
        }
    }) { Text("Install Android voices ↗") }
}
@Composable
private fun VisionCard(vm: ChatModel, ranking: Ranking) {
    val saved = vm.savedHashes
    val ready = visionReady(saved)
    val size = vm.capacity.visionLabel(saved)
    val plan = vm.capacity.plan(visionFiles, saved)
    val started = visionFiles.any { vm.present(it) || vm.capacity.savedBytes(it) > 0 }
    val fit = vm.photoFit
    var ask by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    val action = when {
        ready -> "Ask"
        plan.bytes == 0L -> "Verify"
        started -> "Resume"
        else -> "Download"
    }
    Section("Photo questions")
    RepoLink(visionModel.repo, visionModel.name)
    Text(visionModel.profile(), color = Violet, fontSize = 13.sp)
    Text(visionModel.advice(), color = Quiet, fontSize = 14.sp)
    Text("~${ramLabel(visionModel.memoryBudget(), true)} RAM · ggml-org", color = Quiet, fontSize = 13.sp)
    snapshots[visionModel.repo]?.let { Text(it.caption(ranking), color = Quiet, fontSize = 13.sp) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$size · ${fit.status}" + if (ready) " · Installed" else "", Modifier.weight(1f),
            fontSize = 13.sp, color = if (fit.allowed) Quiet else MaterialTheme.colorScheme.error)
        TextButton({ if (ready) { vm.photoQuestion = vm.photoQuestion ?: PhotoQuestion(); ask = true } else confirm = true },
            enabled = vm.engineIdle && (if (ready) fit.allowed else plan.ready)) { Text(action) }
        if (started) Action(Mark.Close, "Remove SmolVLM files", vm.engineIdle) { remove = true }
    }
    HorizontalDivider(color = Rule)
    if (ask) vm.photoQuestion?.let { held -> PhotoDialog(vm, held) { ask = false } }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("$action SmolVLM?") },
        text = { Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            RepoLink(visionModel.repo, visionModel.repo)
            Text("$size · ${fit.status}\n\nPhoto questions need both the model and visual encoder. Keep the app open until both files are verified. A server without resume support may restart a file.")
        } }, confirmButton = { TextButton({ vm.downloadBatch(visionFiles); confirm = false }, enabled = vm.engineIdle && plan.ready) { Text(action) } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    if (remove) AlertDialog(onDismissRequest = { remove = false }, title = { Text("Remove SmolVLM?") },
        text = { Text("Remove the model, visual encoder and any partial downloads. Your photos won’t change.") },
        confirmButton = { TextButton({
            for (file in visionFiles) {
                if (vm.present(file)) vm.uninstall(file)
                vm.discardDownload(file)
            }
            remove = false
        }, enabled = vm.engineIdle) { Text("Remove") } },
        dismissButton = { TextButton({ remove = false }) { Text("Cancel") } })
}
