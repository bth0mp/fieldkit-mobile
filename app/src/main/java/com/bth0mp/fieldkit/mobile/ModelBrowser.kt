package com.bth0mp.fieldkit.mobile

import android.content.Intent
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

@Composable
fun ColumnScope.ModelBrowser(vm: ChatModel, images: () -> Unit, chat: () -> Unit) {
    LaunchedEffect(vm.downloading, vm.rendering) {
        while (true) { vm.refresh(); kotlinx.coroutines.delay(15000) }
    }
    var setup by remember { mutableStateOf(false) }
    var terms by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var download by remember { mutableStateOf<LocalModel?>(null) }
    var discard by remember { mutableStateOf<LocalModel?>(null) }
    var remove by remember { mutableStateOf<LocalModel?>(null) }
    val focus = LocalFocusManager.current
    val repo = vm.repo
    val repos = vm.repos
    fun find() { focus.clearFocus(); vm.findModels() }
    fun reset() { vm.clearSearch(); vm.keywords = ""; focus.clearFocus() }
    fun choose(model: LocalModel) {
        val local = vm.installed.find { it.sha == model.sha }
        if (vm.busy || vm.rendering) { vm.error = "Wait for the current reply to finish."; return }
        if (model == pictureModel && vm.pictureReady) { images(); return }
        if (local != null) { vm.select(local); reset(); chat() }
        else download = model
    }
    val tab = vm.browserTab
    val query = vm.keywords.trim()
    fun back() { if (repo != null && !vm.searching) vm.repo = null else reset() }
    BackHandler(repos != null || vm.searching || vm.keywords.isNotEmpty()) { back() }
    Heading("Models") {
        if (vm.keywords.isNotEmpty()) TextButton(onClick = ::reset) { Text("Clear") }
        else TextButton(onClick = { vm.refresh(); setup = true }, enabled = vm.downloading == null && !vm.busy && !vm.rendering) {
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
    OutlinedTextField(vm.keywords, { vm.clearSearch(); vm.keywords = it.take(140) },
        Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true,
        placeholder = { Text("Search ${tab.name.lowercase()} models", fontSize = 15.sp) },
        shape = RoundedCornerShape(17.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule, unfocusedContainerColor = Panel),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
        trailingIcon = { Action(Mark.Search, "Search Hugging Face", query.isNotEmpty() && !vm.searching) { find() } })
    if (query.isNotEmpty() && repos == null && !vm.searching) {
        TextButton(::find) { Text("Search Hugging Face online →") }
    }
    if (vm.searching) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
    val transfer = vm.downloading
    if (transfer != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val status = if (vm.percent == 100) "Verifying" else "${vm.percent}%"
            Text("${vm.progressLabel}${transfer.name}  ·  $status", Modifier.weight(1f), color = Violet)
            TextButton(onClick = { vm.cancelDownload() }) { Text("Pause") }
        }
        LinearProgressIndicator({ vm.percent / 100f }, Modifier.fillMaxWidth())
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(tab, query, repo, repos) { scroll.scrollToItem(0) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, contentPadding = PaddingValues(vertical = 12.dp)) {
        if (repo != null) {
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Mark.Back, "Back to results", !vm.searching) { back() }
                RepoLink(repo, repo)
            } }
            if (!vm.searching && vm.choices.isEmpty()) item { Text("No public LiteRT-LM files under 4 GB with a checksum.", color = Quiet) }
            items(vm.choices) { model ->
                ModelRow(vm, model, model.file, { choose(model) })
            }
        } else {
            if (tab == ModelTab.Voice && query.isEmpty()) item { SystemVoice() }
            val shelf = when (tab) {
                ModelTab.Text -> vm.installed + vm.pausedModels.filterNot { it == pictureModel } + catalog
                ModelTab.Image -> listOf(pictureModel)
                ModelTab.Voice -> emptyList()
            }.distinctBy { it.sha }.filter { it.matchesModel(query) }
            val pick = vm.capacity.recommended(vm.savedHashes)
            if (tab != ModelTab.Voice && query.isEmpty()) item {
                val ram = vm.capacity.available / 100_000_000L
                Text("${ram / 10}.${ram % 10} GB RAM available   ·   ${vm.capacity.disk / 1_000_000_000} GB free", color = Quiet, fontSize = 13.sp)
            }
            val (local, missing) = shelf.partition(vm::present)
            val (paused, options) = missing.partition { vm.capacity.savedBytes(it) > 0 }
            if (local.isNotEmpty()) item { Section("On this phone") }
            items(local) { model -> ModelRow(vm, model, model.name, { choose(model) }, { remove = model }) }
            if (paused.isNotEmpty()) item { Section(if (transfer == null) "Paused downloads" else "Saved progress") }
            items(paused) { model -> ModelRow(vm, model, model.name, { choose(model) }, { discard = model }) }
            if (options.isNotEmpty()) item { Section(if (tab == ModelTab.Image) "Image generation" else "Suggested downloads") }
            items(options.sortedByDescending { it == pick }) { model ->
                if (model == pick) Text("Recommended for this phone", fontSize = 13.sp, color = Violet)
                ModelRow(vm, model, model.name, { choose(model) })
            }
            val links = repos ?: exploreModels.filter { it.tab == tab && it.matches(query) }
            if (links.isNotEmpty()) {
                item {
                    Section("Hugging Face")
                    if (tab != ModelTab.Text) Text("Browse only · these models don’t run in this app.", color = Quiet, fontSize = 14.sp)
                }
                items(links) { hit ->
                    Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            RepoLink(hit.repo, hit.repo.substringAfter('/'))
                            Text("${hit.repo.substringBefore('/')} · ${hit.task}", color = Quiet, fontSize = 13.sp)
                        }
                        if (tab == ModelTab.Text) TextButton({ vm.findModels(hit.repo) }) { Text("Check files") }
                    }
                    HorizontalDivider(color = Rule)
                }
            } else if (repos != null || (shelf.isEmpty() && query.isNotEmpty() && !vm.searching)) item {
                Text(if (repos != null) "No public results on Hugging Face." else "No local matches. Try another name or search online.", color = Quiet)
            }
            if (tab != ModelTab.Voice) item {
                Text("Load estimates memory demand, not answer quality. Fit depends on available RAM and storage. “Ran here” means this phone produced a reply or image.",
                    Modifier.padding(top = 16.dp), color = Quiet, style = MaterialTheme.typography.bodySmall)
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
                Text("${model.file}\n\n${model.profile()} · ${vm.fit(model).status}\n${model.advice()}")
                if (saved in 1 until model.size) Text("\n${vm.capacity.downloadLabel(model)}. If the server can’t resume, the full file will download again.")
                Text("\nKeep the app open until verification finishes.")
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
        text = { Text("Your saved chats will stay on this phone.") },
        confirmButton = { TextButton(onClick = { vm.uninstall(model); remove = null }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }) }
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
private fun ModelRow(vm: ChatModel, model: LocalModel, title: String, choose: () -> Unit, remove: (() -> Unit)? = null) {
    val local = vm.present(model)
    val fit = vm.fit(model)
    val enabled = vm.downloading == null && !vm.busy && !vm.rendering
    val action = when {
        local -> if (model == pictureModel) "Create" else "Use"
        vm.capacity.savedBytes(model) == model.size -> "Verify"
        vm.capacity.savedBytes(model) > 0 -> "Resume"
        else -> "Download"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        RepoLink(model.repo, title)
        Text(model.profile(), color = Violet, fontSize = 13.sp)
        Text(model.advice(), color = Quiet, fontSize = 14.sp)
        if (remove != null && !local) Text(model.file, color = Quiet, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val size = if (local) model.label else vm.capacity.downloadLabel(model)
            Text("$size · ${fit.status}" + if (model == vm.active) " · In use" else "", Modifier.weight(1f),
                fontSize = 13.sp, color = if (fit.allowed) Quiet else MaterialTheme.colorScheme.error)
            TextButton(choose, enabled = enabled && (local || fit.allowed)) { Text(action) }
            if (remove != null) Action(Mark.Close, if (local) "Remove ${model.name}" else "Discard ${model.name}", enabled, remove)
        }
    }
    HorizontalDivider(color = Rule)
}

@Composable
private fun SystemVoice() {
    val context = LocalContext.current
    Section("Read aloud")
    Text("Chats uses your Android voice engine. Install an offline voice for your language, then tap Read aloud under an answer.",
        color = Quiet, fontSize = 14.sp)
    TextButton({
        try { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
        catch (_: Exception) {
            Toast.makeText(context, "Open Text-to-speech in Android settings to install a voice.", Toast.LENGTH_LONG).show()
        }
    }) { Text("Install Android voices ↗") }
}
