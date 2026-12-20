package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// A finished reply whose chat could not be saved. It is held in memory while the chat screen stays open.
// Only Save again and Discard leave this state. Until then the chat stays busy, so nothing new is sent.
internal class UnsavedReply(val draft: String, val source: Passage?, val reply: Turn, private val log: ThreadLog) {
    private enum class Step { Open, Saving, Saved, Discarded }
    // Both are Compose state: the dialog is drawn from them and has to be drawn again when they change.
    private var step by mutableStateOf(Step.Open)

    // Set when a save fails again. Null before that.
    var reason by mutableStateOf<String?>(null)
        private set
    val saving get() = step == Step.Saving

    // The chat to write. Null when a save is already running or the choice is closed.
    fun beginSave(): ThreadLog? {
        if (step != Step.Open) return null
        step = Step.Saving
        return log
    }

    fun saved(): Boolean {
        if (step != Step.Saving) return false
        step = Step.Saved
        return true
    }

    fun failedAgain(): Boolean {
        if (step != Step.Saving) return false
        step = Step.Open
        reason = "Still not saved. Check free space, then try again."
        return true
    }

    fun discard(): Boolean {
        if (step != Step.Open) return false
        step = Step.Discarded
        return true
    }
}

// The label of the button that stands where Send was while the chat is busy. Only "Stop" can be tapped.
internal fun replyButtonLabel(canStop: Boolean, saving: Boolean, stopped: Boolean, unsaved: Boolean) = when {
    canStop -> "Stop"
    saving -> "Saving…"
    stopped -> "Reply stopped"
    unsaved -> "Reply not saved"
    else -> "Stopping…"
}

// Same layout as the stop choice. Escape does nothing: the owner must choose one of the two buttons.
@Composable
internal fun UnsavedReplyChoice(vm: ChatModel, choice: UnsavedReply) {
    val large = vm.appearance.large
    AlertDialog(onDismissRequest = {}, containerColor = Panel,
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Reply not saved", style = MaterialTheme.typography.titleLarge)
                Text("This chat could not be saved on this phone. Free some space, then save again; the reply is kept only while this screen stays open.")
                choice.reason?.let { Text(it, color = Violet) }
                val body = chatBodyStyle(large)
                Text(choice.draft, color = Violet, style = body)
                Text(choice.reply.answer, style = body)
            }
        }, confirmButton = {
            TextButton({ vm.saveUnsaved(choice) }, enabled = !choice.saving) { Text(if (choice.saving) "Saving…" else "Save again") }
        }, dismissButton = {
            TextButton({ vm.discardUnsaved(choice) }, enabled = !choice.saving) { Text("Discard") }
        })
}
