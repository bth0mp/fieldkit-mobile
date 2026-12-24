package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CancellationException

// Organizing a chat saves every turn again, so never substitute text for malformed bytes.
internal fun decodeSavedChat(bytes: ByteArray): String = try {
    bytes.decodeToString(throwOnInvalidSequence = true)
} catch (e: java.nio.charset.CharacterCodingException) {
    throw IllegalArgumentException("Invalid saved chat UTF-8.", e)
}

// damaged: a format error, so the file is damaged. unreadable: any other failure. Neither file is moved.
internal data class ShelfRead<T>(val chats: List<T>, val damaged: List<File>, val unreadable: List<File>) {
    val failed get() = unreadable.isNotEmpty()
}

// A format error means damage: the file is listed and never moved. Any other failure only marks the
// file as unreadable, so it is read again on Try again. Cancellation is never swallowed.
internal fun <T> shelfRead(files: List<File>, read: (File) -> T): ShelfRead<T> {
    val chats = mutableListOf<T>()
    val damaged = mutableListOf<File>()
    val unreadable = mutableListOf<File>()
    for (file in files) {
        try {
            chats += read(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e.isDamage()) damaged += file else unreadable += file
        }
    }
    return ShelfRead(chats, damaged, unreadable)
}

// History notice for chats that could not be read. Nothing is removed without the confirmation.
@Composable
internal fun ChatShelfNotes(vm: ChatModel) {
    var discard by remember { mutableStateOf<File?>(null) }
    if (vm.chatsFailed) {
        Text("Chats could not be loaded. Check storage, then try again.", color = Violet)
        TextButton({ vm.retryChats() }) { Text("Try again") }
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

// The last row of the History list while chats are on disk but not read. Each batch is 150 chats or 4 MB.
@Composable
internal fun OlderChatsRow(vm: ChatModel) {
    val count = vm.olderChats.size
    Text(if (count == 1) "1 older chat is not loaded." else "$count older chats are not loaded.",
        Modifier.padding(vertical = 8.dp), color = Quiet)
    TextButton({ vm.loadOlderChats() }, enabled = !vm.loadingOlder) { Text("Load older chats") }
}
