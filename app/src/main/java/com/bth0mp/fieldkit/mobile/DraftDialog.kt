package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun DraftDialog(recovery: DraftRecovery, home: HomeComposer, close: () -> Unit) {
    var erase by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf<HomeMode?>(null) }
    AlertDialog(onDismissRequest = close, title = { Text("Home draft recovery") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Save current and future Home text on this phone, including searches. Private app storage, not encrypted by Fieldkit. No attachments.")
            Text("While this is on, Fieldkit also keeps the message you are writing in Chats and a sent question that has no reply yet (never from a temporary chat), and writes an unsaved note edit to the Notes draft when you leave the app. With it off, all of these stay in memory only. A note draft you keep yourself with Keep draft is separate: it is stored with this on or off.", color = Quiet)
            Text("Saves after a short pause. Clearing or handing off text removes its copy after the next save. Library searches stay until cleared.", color = Quiet)
            if (recovery.busy) Text("Updating…")
            if (recovery.failed) {
                Text("Recovery paused. Copies may remain or be out of date. Check storage and reload before continuing.", color = Violet)
                OutlinedButton({
                    erase = false
                    discard = null
                    if (!recovery.busy) recovery.load()
                }, enabled = !recovery.busy) { Text("Reload copies") }
            }
            if (recovery.invalid.isNotEmpty()) {
                Text("Cannot save blank, invalid or over-limit text: ${recovery.invalid.joinToString()}. Last good copies are kept.", color = Violet)
            }
            if (recovery.enabled && !recovery.failed) {
                Text(if (recovery.saving) "Saving changes…" else "Recovery is on.")
                if (recovery.pending.isNotEmpty()) {
                    Text("New input in each listed mode stays in memory only until you restore or discard its saved copy. Restore does not send or submit.")
                }
                recovery.pending.forEach { (mode, text) ->
                    HorizontalDivider()
                    Text(mode.name, color = Violet)
                    Text(text)
                    if (home.occupied(mode)) {
                        Text("Clear the $mode field and any attached guide before restoring. Discard keeps your current input and resumes saving it.")
                    } else {
                        Button({ if (recovery.restore(mode, text)) close() }, enabled = !recovery.busy) { Text("Restore $mode") }
                    }
                    TextButton({
                        if (discard != mode) discard = mode
                        else if (!recovery.busy && recovery.pending[mode] == text) {
                            discard = null
                            recovery.discard(mode, text)
                        }
                    }, enabled = !recovery.busy) {
                        Text(if (discard == mode) "Confirm discard of $mode copy" else "Discard $mode copy")
                    }
                }
            }
            if (recovery.enabled || recovery.failed) {
                HorizontalDivider()
                if (erase) Text("Delete all Home recovery copies and the kept Chats message? Text already on screen will stay in memory. A Notes draft stays until you discard it in Notes.")
                OutlinedButton({
                    if (!erase) erase = true
                    else if (!recovery.busy && (recovery.enabled || recovery.failed)) {
                        erase = false
                        recovery.disable()
                    }
                }, enabled = !recovery.busy) { Text(if (erase) "Confirm turn off and erase" else "Turn off and erase") }
            } else if (!recovery.busy) {
                Button({ if (!recovery.busy && !recovery.enabled && !recovery.failed) recovery.enable() }) {
                    Text("Turn on and save drafts")
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
}
