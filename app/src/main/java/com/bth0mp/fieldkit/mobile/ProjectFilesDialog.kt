package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun ProjectFilesButton(vm: ChatModel, books: LibraryModel, project: String) {
    var open by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Action(Mark.Book, "Project files", !vm.busy && !vm.organizing) {
        focus.clearFocus()
        if (vm.source != null) vm.error = "Detach or send the current passage before changing project files."
        else open = true
    }
    if (!open) return
    val root = LocalContext.current.noBackupFilesDir
    val id = vm.thread.id
    val question = vm.draft
    val files = remember(books.files, books.linked) { books.sources() }
    key(files, question) {
        var search by remember { mutableStateOf<FileSelection?>(null) }
        val selection = search
        if (selection == null) {
            ProjectPicker(project, files, question, { ProjectSources(root, project) }, { open = false }) { search = it }
        } else {
            EvidenceSheet(question.trim(), books, emptyList(), vm.active != null, { search = null }, selection) { passage ->
                if (vm.thread.id == id && vm.thread.project == project && vm.draft == question &&
                    !vm.temporary && !vm.reviewing && vm.source == null && !vm.busy && !vm.organizing && selection.allows(passage)) {
                    vm.source = passage
                } else vm.error = "The chat or selection changed. Nothing attached."
                open = false
            }
        }
    }
}

@Composable
private fun ProjectPicker(project: String, files: List<ShelfSource>, question: String, store: () -> ProjectSources,
                          close: () -> Unit, search: (FileSelection) -> Unit) {
    val scope = rememberCoroutineScope()
    val choices = remember(files) { files.groupBy { it.projectKey } }
    var saved by remember { mutableStateOf<FileSelection?>(null) }
    var picks by remember { mutableStateOf(emptySet<String>()) }
    var working by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try {
            val initial = withContext(Dispatchers.IO) { store().load() }
            picks = initial.versions.keys
            saved = initial
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "Couldn’t read this selection. Search is off. Save a replacement to continue." }
        finally { working = false }
    }
    val keys = remember(picks, choices) { (picks - choices.keys).toList() + choices.keys }
    val valid = picks.all { choices[it]?.size == 1 }
    val current = saved?.takeIf { it.versions.keys == picks && picks.isNotEmpty() && valid }
    val ready = question.isNotBlank() && question.length <= 1500
    AlertDialog(onDismissRequest = close, containerColor = Panel,
        title = { Text("Project files") }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(project, color = Violet)
                    Text("${picks.size} of $PROJECT_FILE_LIMIT · Save pins the current versions for all chats with this project name. Clear all and save to turn off search.")
                    if (files.isEmpty()) Text("Add text or ZIM files in Library first.", color = Quiet)
                    if (!ready) Text("Type a question in Chats first (up to 1,500 characters).", color = Quiet)
                    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (notice.isNotEmpty()) Text(notice, color = Violet)
                    if (!valid) Text("Remove unavailable or duplicate entries before saving.", color = Violet)
                    TextButton({ picks = emptySet(); notice = "" }, enabled = !working && picks.isNotEmpty()) { Text("Clear all") }
                }
                items(keys, key = { it }) { key ->
                    val file = choices[key]?.singleOrNull()
                    val checked = key in picks
                    val enabled = !working && (checked || (file != null && picks.size < PROJECT_FILE_LIMIT))
                    Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                        picks = if (it) picks + key else picks - key
                        notice = ""
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, enabled = enabled)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(file?.name ?: "Unavailable or duplicate")
                            val kind = if (file == null) "Check Library" else if (file.identity.startsWith("link:")) "Linked" else "Copy"
                            Text("$kind · ${key.take(8)}", color = Quiet)
                        }
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = {
                if (working) return@TextButton
                val selected = picks.map { choices.getValue(it).single() }
                working = true
                notice = ""
                scope.launch {
                    try {
                        saved = withContext(Dispatchers.IO) { store().save(selected) { ensureActive() } }
                        notice = if (selected.isEmpty()) "Selection cleared." else "Current versions saved."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { notice = "Couldn’t save. Check file access and free space." }
                    finally { working = false }
                }
            }, enabled = !working && valid) { Text("Save versions") }
            Button({ current?.let(search) }, enabled = !working && current != null && ready) { Text("Search") }
        }, dismissButton = { TextButton(close) { Text("Close") } })
}
