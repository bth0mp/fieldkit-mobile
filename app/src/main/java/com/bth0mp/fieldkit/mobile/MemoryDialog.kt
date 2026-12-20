package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private const val RETENTION = "Forgetting or expiry removes a fact from memory search and future selections. Existing messages can still be searched and recalled. Chat exports keep their text. Keyboards and copied or shared text are outside Fieldkit’s control."

private class FactEdit(val previous: ProjectFact?, wording: String) {
    var text by mutableStateOf(wording)
    var source by mutableStateOf(previous?.source.orEmpty())
    var expiry by mutableLongStateOf(previous?.expires ?: 0L)
}

// Owned by the chat ViewModel through rotation, never a saved-state or Home draft.
internal class MemoryPanel(val project: String, val selection: String? = null) {
    var loaded by mutableStateOf<List<ProjectFact>?>(null)
    var query by mutableStateOf("")
    var selecting by mutableStateOf(selection != null)
    var field by mutableStateOf(TextFieldValue(selection.orEmpty()))
    private var edit by mutableStateOf<FactEdit?>(null)
    var deleting by mutableStateOf<ProjectFact?>(null)
    var notice by mutableStateOf("")

    private var working by mutableStateOf(false)

    @Composable
    fun Show(scope: CoroutineScope, close: () -> Unit) {
        val root = LocalContext.current.noBackupFilesDir
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(this) {
            if (loaded == null) try {
                loaded = withContext(Dispatchers.IO) { ProjectMemory(root, project).load() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { notice = "Couldn’t open memory. Close and try again." }
        }
        LaunchedEffect(loaded) {
            while (true) {
                now = System.currentTimeMillis()
                val next = loaded.orEmpty().map { it.expires }.filter { it > now }.minOrNull() ?: break
                delay((next - now).coerceAtMost(60000))
            }
        }
        val saved = loaded.orEmpty()
        val active = saved.matching("", now)
        fun save(next: List<ProjectFact>) {
            if (working || loaded == null) return
            working = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { ProjectMemory(root, project).replace(saved, next) { ensureActive() } }
                    loaded = next
                    deleting = null; edit = null; query = ""; notice = "Memory updated."
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { notice = "Couldn’t confirm this change. Check storage and reopen memory before retrying." }
                finally { working = false }
            }
        }
        val editor = edit
        val remove = deleting
        fun back() {
            if (working) return
            notice = ""
            when {
                remove != null -> deleting = null
                editor != null -> edit = null
                else -> close()
            }
        }
        val range = field.selection
        val length = range.max - range.min
        val candidate = editor?.let {
            runCatching { ProjectFact(it.text, it.source, it.expiry, it.previous != null) }.getOrNull()
        }
        val others = active.filterNot { it == editor?.previous }
        // The file holds at most FACT_LIMIT facts. Expired ones stay on it until they are forgotten.
        val full = saved.count { it != editor?.previous } >= FACT_LIMIT
        AlertDialog(onDismissRequest = ::back, title = { Text(when {
            selecting -> "Select text"
            editor != null -> if (editor.previous == null) "Remember in this project?" else "Edit fact?"
            remove != null -> "Forget fact?"
            else -> "Review memory"
        }) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Project · $project", color = Violet)
                if (notice.isNotEmpty()) Text(notice, color = Violet)
                if (loaded == null && notice.isEmpty() || working) LinearProgressIndicator()
                when {
                    selecting -> {
                        Text("Long press and select 1–500 characters. Nothing is saved until you confirm.")
                        OutlinedTextField(field, { if (it.text == selection) field = it }, readOnly = true, maxLines = 9)
                        Text("$length selected")
                    }
                    remove != null -> { Text(remove.text); Text(RETENTION) }
                    editor != null -> {
                        editor.previous?.let { Text("Currently saved: ${it.text}") }
                        OutlinedTextField(editor.text, { if (it.length <= 500) editor.text = it },
                            label = { Text("Wording · ${editor.text.length}/500") }, maxLines = 5, enabled = !working)
                        OutlinedTextField(editor.source, { if (it.length <= 160) editor.source = it },
                            label = { Text("Optional source · private") }, maxLines = 2, enabled = !working)
                        Text("Only the wording can be sent, and only when you select it for a reply.")
                        Text(expiryLabel(editor.expiry))
                        listOf(0, 1, 7, 30).forEach { days ->
                            TextButton({ editor.expiry = if (days == 0) 0L else System.currentTimeMillis() + days * 86400000L }, enabled = !working) {
                                Text(if (days == 0) "No expiry" else "Expire in $days day" + if (days == 1) "" else "s")
                            }
                        }
                        if (candidate != null) {
                            if (candidate.conflicts(others)) Text("Possible conflict. Other facts won’t be overwritten.", color = Violet)
                            if (others.any { it.text == candidate.text }) Text("Already saved. Edit that fact instead.")
                        }
                        if (full) Text(if (saved.size > active.size) "Memory full. Forget a fact first. Expired facts count too."
                            else "Memory full. Forget a fact first.")
                    }
                    loaded != null -> {
                        Text("${saved.size}/$FACT_LIMIT saved · exact project name, even if reused. Expired entries are not used. They stay listed, and count toward the limit, until you forget them.")
                        Text(RETENTION, color = Quiet)
                        OutlinedTextField(query, { query = it.take(160) }, singleLine = true, label = { Text("Search active facts") })
                        val matches = if (query.isBlank()) saved else saved.matching(query, now)
                        if (matches.isEmpty()) Text("No matching facts.")
                        matches.forEach { fact ->
                            HorizontalDivider()
                            FactWarnings(fact, active)
                            Text(fact.text)
                            if (fact.source.isNotEmpty()) Text("Source · ${fact.source}")
                            Text((if (fact.active(now)) "" else "Expired · ") + expiryLabel(fact.expires), color = Quiet)
                            Row {
                                if (fact.active(now)) TextButton({ notice = ""; edit = FactEdit(fact, fact.text) }) { Text("Edit") }
                                TextButton({ notice = ""; deleting = fact }) { Text("Forget") }
                            }
                        }
                    }
                }
            }
        }, confirmButton = {
            when {
                selecting -> Button({
                    edit = FactEdit(null, field.text.substring(range.min, range.max)); selecting = false
                }, enabled = length in 1..500 && loaded != null) { Text("Review selection") }
                remove != null -> Button({ save(saved - remove) }, enabled = !working) { Text("Forget") }
                editor != null -> Button({
                    val time = System.currentTimeMillis()
                    val next = candidate?.let { factsAfterSave(saved, editor.previous, it) }
                    when {
                        candidate == null || !candidate.active(time) || editor.previous?.active(time) == false ->
                            notice = "This fact expired. Check the expiry or cancel."
                        next == null -> notice = "Memory full. Forget a fact first."
                        else -> save(next)
                    }
                }, enabled = !working && candidate != null && !full && others.none { it.text == candidate.text }) {
                    Text(if (editor.previous == null) "Remember" else "Save changes")
                }
                else -> TextButton(close) { Text("Done") }
            }
        }, dismissButton = {
            if (selecting || editor != null || remove != null) TextButton(::back, enabled = !working) { Text("Cancel") }
        })
    }
}

private fun expiryLabel(time: Long) = if (time == 0L) "No expiry" else "Expiry: ${DateFormat.getDateTimeInstance().format(Date(time))}"

@Composable
internal fun FactWarnings(fact: ProjectFact, active: List<ProjectFact>) {
    if (fact.changed) Text("Edited fact", color = Violet)
    if (fact.conflicts(active)) Text("Possible conflict · compare wording", color = Violet)
}

@Composable
internal fun MemoryDirectory(vm: ChatModel, close: () -> Unit) {
    val root = LocalContext.current.noBackupFilesDir
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<ProjectMemory.Companion.Scan?>(null) }
    var failed by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var discard by remember { mutableStateOf<java.io.File?>(null) }
    fun reload() = scope.launch {
        try {
            found = withContext(Dispatchers.IO) { ProjectMemory.scan(root) }
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    LaunchedEffect(Unit) { reload() }
    AlertDialog(onDismissRequest = close, title = { Text("Review memory") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Open a project chat and choose Remember under a reply to select text.")
            val scan = found
            if (failed) Text("Couldn’t list saved projects.")
            else if (scan == null) LinearProgressIndicator()
            else {
                if (scan.projects.isEmpty() && scan.damaged.isEmpty()) Text("No saved facts.")
                scan.projects.forEach { project ->
                    TextButton({ close(); vm.showMemory(MemoryPanel(project)) }) { Text(project) }
                }
                if (scan.damaged.isNotEmpty()) {
                    Text("${scan.damaged.size} saved memory file(s) can’t be read. Other projects are unaffected.", color = Violet)
                    scan.damaged.forEach { file -> TextButton({ discard = file }) { Text("Remove damaged memory file") } }
                }
            }
            if (notice.isNotEmpty()) Text(notice, color = Violet)
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
    discard?.let { file ->
        AlertDialog(onDismissRequest = { discard = null }, title = { Text("Remove damaged memory?") },
            text = { Text("This file cannot be read, so its facts cannot be shown. Removing it cannot be undone.") },
            confirmButton = {
                TextButton({
                    discard = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { ProjectMemory.removeDamaged(root, file) }
                            notice = "Damaged memory removed."
                            reload()
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { notice = "Couldn’t remove this file. Check storage and try again." }
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton({ discard = null }) { Text("Cancel") } })
    }
}
