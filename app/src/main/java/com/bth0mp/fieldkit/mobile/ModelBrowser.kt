package com.bth0mp.fieldkit.mobile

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
    val context = androidx.compose.ui.platform.LocalContext.current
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
    fun back() { if (repo != null && !vm.searching) vm.repo = null else reset() }
    BackHandler(repos != null || vm.searching) { back() }
    Heading("Models") {
        if (repos != null || vm.searching) TextButton(onClick = ::reset) { Text("Done") }
    }
    OutlinedTextField(vm.keywords, { vm.clearSearch(); vm.keywords = it.take(140) }, Modifier.fillMaxWidth(),
        singleLine = true, placeholder = { Text("Search Hugging Face", fontSize = 15.sp) },
        shape = RoundedCornerShape(17.dp), colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule, unfocusedContainerColor = Panel),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { find() }),
        trailingIcon = { Action(Mark.Search, "Search models", vm.keywords.isNotBlank() && !vm.searching) { find() } })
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
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp)) {
        if (repo != null) {
            item { Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Mark.Back, "Back to results", !vm.searching) { back() }
                Text(repo, fontWeight = FontWeight.Medium)
            } }
            if (!vm.searching && vm.choices.isEmpty()) item { Text("No public LiteRT-LM files under 4 GB with a checksum.", color = Quiet) }
            items(vm.choices) { model ->
                ModelRow(model.file, vm.capacity.downloadLabel(model), vm.fit(model), model.advice(), vm.installed.any { it.sha == model.sha }, transfer == null) { choose(model) }
            }
        } else if (repos != null) {
            item { Text(if (repos.isEmpty()) "No public LiteRT-LM results. Try a different name." else "Hugging Face  /  LiteRT-LM", color = Quiet, fontSize = 14.sp) }
            items(repos) { id ->
                Row(Modifier.fillMaxWidth().clickable { vm.findModels(id) }.padding(vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(id.substringAfter('/'), fontWeight = FontWeight.Medium)
                        Text(id.substringBefore('/') + "  ·  Pick a file to check fit", color = Quiet, fontSize = 14.sp)
                    }
                    Text("›", color = Quiet, fontSize = 24.sp)
                }
                HorizontalDivider(color = Rule)
            }
        } else {
            item {
                val ram = vm.capacity.available / 100_000_000L
                Text("${ram / 10}.${ram % 10} GB RAM available   ·   ${vm.capacity.disk / 1_000_000_000} GB free", color = Quiet, fontSize = 13.sp)
            }
            item {
                val pick = vm.capacity.recommended(vm.savedHashes)
                Surface(onClick = { vm.refresh(); setup = true }, enabled = transfer == null && !vm.busy && !vm.rendering,
                    modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(), color = Panel, shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Offline setup", fontWeight = FontWeight.SemiBold, color = Violet)
                            Text(pick?.let { "Recommended: ${it.name}" } ?: "Choose models for this phone", fontSize = 14.sp)
                        }
                        Glyph(Mark.Download, Violet)
                    }
                }
            }
            val paused = vm.pausedModels
            if (transfer == null && paused.isNotEmpty()) {
                item { Section("Paused downloads") }
                items(paused) { model ->
                    Text(model.name, fontWeight = FontWeight.Medium)
                    Text(model.file, color = Quiet, fontSize = 13.sp)
                    Text(vm.capacity.downloadLabel(model), color = Violet)
                    Row {
                        TextButton(onClick = { choose(model) }) { Text("Resume") }
                        TextButton(onClick = { discard = model }) { Text("Discard") }
                    }
                }
            }
            if (vm.installed.isNotEmpty()) {
                item { Section("On this phone") }
                items(vm.installed) { model ->
                    Surface(color = Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { choose(model) }.padding(vertical = 14.dp)) {
                                Text(model.name, fontWeight = FontWeight.SemiBold)
                                Text(model.advice(), fontSize = 13.sp, color = Quiet)
                                Text("${model.label}  ·  ${vm.fit(model).status}" + if (model == vm.active) "  ·  In use" else "",
                                    fontSize = 14.sp, color = Violet)
                            }
                            Action(Mark.Close, "Remove ${model.name}", !vm.busy && !vm.rendering && transfer == null) { remove = model }
                        }
                    }
                }
            }
            val options = catalog.filterNot { vm.present(it) || (transfer == null && it in paused) }
            if (options.isNotEmpty()) item { Section("Suggested downloads") }
            items(options) { model ->
                ModelRow(model.name, model.label, vm.fit(model), model.advice(), false, transfer == null) { choose(model) }
            }
            item { Section("Image generation") }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        ModelRow(pictureModel.name, vm.capacity.downloadLabel(pictureModel), vm.fit(pictureModel), pictureModel.advice(), vm.pictureReady, transfer == null) { choose(pictureModel) }
                    }
                    if (vm.pictureReady) Action(Mark.Close, "Remove image model", !vm.rendering && transfer == null) { remove = pictureModel }
                }
            }
            item { Text("Fit is estimated from memory and storage. “Ran here” means a reply or image was created on this device. Search by name or owner/repository for more chat models.",
                Modifier.padding(top = 20.dp), color = Quiet, style = MaterialTheme.typography.bodySmall) }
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
                Text("${model.repo}\n${model.file}\n\n${vm.fit(model).status}  ·  ${model.advice()}")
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
private fun ModelRow(name: String, info: String, fit: Fit, advice: String, local: Boolean, enabled: Boolean, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { select() }.padding(vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(name, fontWeight = FontWeight.Medium)
            Text(advice, fontSize = 13.sp, color = Quiet)
            Text("$info  ·  ${fit.status}", fontSize = 14.sp, color = if (fit.allowed) Violet else MaterialTheme.colorScheme.error)
        }
        if (local) Text("Use", color = Violet) else Glyph(Mark.Download, if (enabled) Violet else Quiet)
    }
    HorizontalDivider(color = Rule)
}