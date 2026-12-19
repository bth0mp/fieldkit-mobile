package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow

internal fun ThreadLog.switchPrivacy(work: ChatWork, busy: Boolean, prior: ThreadLog? = null): ThreadLog? {
    if (busy || id != work.id || (!temporary && work.occupied)) return null
    // Restore the selection, not the identity used by in-flight retry and reuse checks.
    if (temporary && prior != null) return prior.takeUnless { it.temporary || it.id == id }?.copy()
    return ThreadLog(temporary = !temporary)
}

@Composable
internal fun ChatContextBar(vm: ChatModel, end: () -> Unit) {
    val work = vm.work
    val project = vm.thread.project
    var start by remember(work) { mutableStateOf(false) }
    var directory by remember { mutableStateOf(false) }
    val ready = !vm.busy && !vm.organizing && !vm.reviewing
    if (vm.temporary) {
        TextButton(end, enabled = ready) { Text("Temporary · No recall · End chat") }
        return
    }
    Row(Modifier.fillMaxWidth()) {
        TextButton({ if (project.isBlank()) directory = true else vm.showMemory(MemoryPanel(project)) },
            Modifier.weight(1f), enabled = ready) {
            Text(if (project.isBlank()) "Review memory" else "Memory · $project", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton({ start = true }, enabled = ready && vm.downloading == null) { Text("Temporary chat") }
    }
    if (directory) MemoryDirectory(vm) { directory = false }
    if (start) AlertDialog(onDismissRequest = { start = false }, title = { Text("Start temporary chat?") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Only the current message goes to the local model. No saved instructions, facts, earlier turns, history, draft recovery or project export. Ending the chat or losing the app process clears this conversation. Existing chats, exports and Home drafts stay as they are. External keyboards and the clipboard may keep text.")
            if (work.occupied) Text("Finish or clear the draft and detach passages first.", color = Violet)
            if (vm.active == null) Text("Choose a local model first.", color = Violet)
        }
    }, confirmButton = {
        Button({ if (vm.switchPrivacy(work)) start = false }, enabled = ready && !work.occupied && vm.active != null && !vm.dictating) { Text("Start") }
    }, dismissButton = { TextButton({ start = false }) { Text("Cancel") } })
}

@Composable
internal fun EndTemporary(vm: ChatModel, cancel: () -> Unit, leave: () -> Unit) {
    val work = remember { vm.work }
    AlertDialog(onDismissRequest = cancel, title = { Text("End temporary chat?") },
        text = { Text("Discard all temporary messages and any unsent draft? They can’t be recovered.") },
        confirmButton = { Button({ if (vm.switchPrivacy(work)) leave() else cancel() },
            enabled = !vm.busy && !vm.reviewing && vm.work == work) { Text("Discard and leave") } },
        dismissButton = { TextButton(cancel) { Text("Stay") } })
}
