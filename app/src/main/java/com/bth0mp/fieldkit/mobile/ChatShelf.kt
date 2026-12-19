package com.bth0mp.fieldkit.mobile

import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.CancellationException

internal data class ShelfRead<T>(val chats: List<T>, val damaged: List<File>, val failed: Boolean)

// A format error means damage: the file is listed and never moved. Any other failure only marks the
// load as failed, so the file is read again on the next try. Cancellation is never swallowed.
internal fun <T> shelfRead(files: List<File>, read: (File) -> T): ShelfRead<T> {
    val chats = mutableListOf<T>()
    val damaged = mutableListOf<File>()
    var failed = false
    for (file in files) {
        try {
            chats += read(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e.isDamage()) damaged += file else failed = true
        }
    }
    return ShelfRead(chats, damaged, failed)
}

// History notice for chats that could not be read. Nothing is removed without the confirmation.
@Composable
internal fun ChatShelfNotes(vm: ChatModel) {
    var discard by remember { mutableStateOf<File?>(null) }
    if (vm.chatsFailed) {
        Text("Chats could not be loaded. Check storage, then try again.", color = Violet)
        TextButton({ vm.loadChats() }) { Text("Try again") }
    }
    if (vm.damagedChats.isNotEmpty()) {
        Text("${vm.damagedChats.size} saved chat file(s) can’t be read. Other chats are unaffected.", color = Violet)
        vm.damagedChats.forEach { file -> TextButton({ discard = file }) { Text("Remove damaged chat file") } }
    }
    discard?.let { file ->
        AlertDialog(onDismissRequest = { discard = null }, title = { Text("Remove damaged chat?") },
            text = { Text("This file cannot be read, so its chat cannot be shown. Removing it cannot be undone.") },
            confirmButton = { TextButton({ discard = null; vm.removeDamagedChat(file) }) { Text("Remove") } },
            dismissButton = { TextButton({ discard = null }) { Text("Cancel") } })
    }
}
