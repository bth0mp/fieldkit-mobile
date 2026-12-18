package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun ProjectExportAction(vm: ChatModel, books: LibraryModel, project: String) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    // Do not restore private payloads or recreate consent from the currently selected chats.
    var pending by remember { mutableStateOf<ProjectDestination?>(null) }
    val picker = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        val destination = pending
        pending = null
        if (uri == null || destination == null) {
            destination?.finish(null)
            working = false
            notice = if (uri == null) "Export canceled." else "Review the project again. Nothing written."
        } else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    check(destination.finish { checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) })
                }
                notice = "Project exported."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "Export failed. Check free space and the destination for a partial file." }
            finally { working = false }
        }
    }
    TextButton(enabled = !working && !vm.busy && !vm.organizing, onClick = { notice = ""; review = true }) {
        Text(if (working) "Exporting…" else "Export project")
    }
    if (notice.isNotEmpty()) Text(notice)
    if (!review) return
    val history = vm.history
    val rule = vm.rules.entries[project]
    var references by remember { mutableStateOf(false) }
    var passages by remember { mutableStateOf(false) }
    var instructions by remember { mutableStateOf(false) }
    val include = references
    val excerpts = include && passages
    val instruction = rule.takeIf { instructions }
    val files = remember(include, books.files, books.linked) { if (include) books.sources() else emptyList() }
    val scroll = rememberScrollState()
    // Replacing the whole preview removes the old confirm button immediately on any scope change.
    key(history, files, include, excerpts, instruction) {
        var ready by remember { mutableStateOf<ProjectSnapshot?>(null) }
        var problem by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            try {
                ready = withContext(Dispatchers.IO) {
                    val pins = if (include) ProjectSources(context.noBackupFilesDir, project).load() else null
                    projectExport(project, history, pins, files, excerpts, instruction) { ensureActive() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                problem = "Couldn’t prepare valid text within 1 MB. Check project files, omit optional details or export chats separately."
            }
        }
        val snapshot = ready
        AlertDialog(onDismissRequest = { review = false }, title = { Text("Export project?") }, text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(project, style = MaterialTheme.typography.titleMedium)
                Text("All saved chats in this project, including titles, pins, questions, answers and model names. No unsent drafts or original files. Messages may quote private material.")
                Text("Unencrypted text. Choose device storage to avoid cloud sync.", color = Violet)
                ExportOption("Include pinned file names, versions and saved references", include) {
                    references = it
                    if (!it) passages = false
                }
                if (include) ExportOption("Include saved passages", excerpts) { passages = it }
                if (rule != null) ExportOption("Include project instruction", instructions) { instructions = it }
                if (snapshot != null) {
                    Text("${snapshot.chats} chats · ${snapshot.turns} turns · ${snapshot.bytes.size} bytes")
                    if (include) Text("${snapshot.pins} pinned files · ${snapshot.unknown} unknown names. Current labels only; versions not rechecked.")
                } else if (problem.isNotEmpty()) Text(problem) else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }, confirmButton = {
            Button(enabled = snapshot != null && !working, onClick = {
                if (snapshot != null && !working && review) {
                    review = false
                    working = true
                    pending = ProjectDestination(snapshot)
                    try { picker.launch("fieldkit-project.txt") }
                    catch (_: Exception) {
                        pending = null
                        working = false
                        notice = "Couldn’t open the file picker."
                    }
                }
            }) { Text("Choose destination") }
        }, dismissButton = { TextButton({ review = false }) { Text("Cancel") } })
    }
}

@Composable
private fun ExportOption(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null)
        Text(label, Modifier.padding(start = 10.dp))
    }
}
