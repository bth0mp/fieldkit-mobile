package com.bth0mp.fieldkit.mobile

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow

internal fun ThreadLog.switchPrivacy(work: ChatWork, busy: Boolean, prior: ThreadLog? = null): ThreadLog? {
    if (busy || id != work.id || (!temporary && work.occupied)) return null
    // Restore the selection, not the identity used by in-flight retry and reuse checks.
    if (temporary && prior != null) return prior.takeUnless { it.temporary || it.id == id }?.copy()
    return ThreadLog(temporary = !temporary)
}

// Temporary chats ask Android to block screenshots and recording while they are on screen.
internal fun captureBlocked(temporary: Boolean): Boolean = temporary

// The chat sets the flag, and clears it later, only when no other screen has set it already.
internal fun claimsCapture(temporary: Boolean, alreadySecure: Boolean): Boolean = captureBlocked(temporary) && !alreadySecure

// Android 13 and later preview copied text. A sensitive clip is hidden in that preview.
// The annotation tells lint that a true result means API 33 or later, so the call it guards is allowed.
@ChecksSdkIntAtLeast(api = 33)
internal fun sensitiveClip(sdk: Int): Boolean = sdk >= 33

// Sets the window flag while a temporary chat is on screen. Leaving the chat clears it, if this chat set it.
@Composable
internal fun SecureWhileTemporary(temporary: Boolean) {
    val window = LocalContext.current.activity()?.window ?: return
    DisposableEffect(temporary) {
        val claimed = claimsCapture(temporary, (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        if (claimed) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (claimed) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatContextBar(vm: ChatModel, largeType: Boolean, end: () -> Unit) {
    val work = vm.work
    val project = vm.thread.project
    var start by remember(work) { mutableStateOf(false) }
    var directory by remember { mutableStateOf(false) }
    val ready = !vm.busy && !vm.organizing && !vm.reviewing
    if (vm.temporary) {
        TextButton(end, enabled = ready) { Text("Temporary · No recall · End chat") }
        return
    }
    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (largeType) 1 else 2) {
        TextButton({ if (project.isBlank()) directory = true else vm.showMemory(MemoryPanel(project)) },
            Modifier.weight(1f), enabled = ready) {
            Text(if (project.isBlank()) "REVIEW MEMORY" else "MEMORY · $project", style = TopoLabel,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        TextButton({ start = true }, Modifier.weight(1f), enabled = ready && vm.downloading == null) {
            Text("TEMPORARY CHAT", style = TopoLabel)
        }
    }
    if (directory) MemoryDirectory(vm) { directory = false }
    if (start) AlertDialog(onDismissRequest = { start = false }, title = { Text("Start temporary chat?") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Only the current message goes to the local model. No saved instructions, facts, earlier turns, history, draft recovery or project export. Ending the chat or losing the app process clears this conversation. Existing chats, exports and Home drafts stay as they are. While the chat is on screen, Android blocks screenshots and screen recording of the app window. External keyboards and the clipboard may keep text.")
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
