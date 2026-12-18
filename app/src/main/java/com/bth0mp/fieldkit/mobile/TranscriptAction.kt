package com.bth0mp.fieldkit.mobile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun TranscriptAction(log: ThreadLog, enabled: Boolean) = key(log.id) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var sources by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    // Never reconstruct the payload from the current chat if Android recreates this screen.
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    val picker = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri: Uri? ->
        val bytes = pending
        pending = null
        if (uri == null || bytes == null) {
            working = false
            notice = if (uri == null) "Export canceled." else "Chat not written. Please export again."
        } else scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(uri.scheme == "content")
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                }
                notice = "Chat exported."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                notice = "Couldn’t finish writing. Check the file and free space."
            } finally { working = false }
        }
    }
    TextButton(enabled = enabled && !working, onClick = { sources = false; confirm = true }) {
        Text(if (working) "Exporting…" else "Export saved chat")
    }
    if (notice.isNotEmpty()) Text(notice)
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Export text file?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Includes the saved title, questions, answers and model names. Messages may quote private notes. Unsaved changes aren’t included.")
                Text("This file is not encrypted. Choose device storage to avoid cloud sync.", color = Violet)
                if (log.turns.any { it.excerpt.isNotEmpty() }) {
                    Row(Modifier.fillMaxWidth().toggleable(sources, role = Role.Checkbox) { sources = it }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(sources, null)
                        Text("Include source names and passages", Modifier.padding(start = 10.dp))
                    }
                }
            }
        }, confirmButton = {
            Button(onClick = {
                confirm = false
                working = true
                notice = ""
                val include = sources
                scope.launch {
                    try {
                        pending = withContext(Dispatchers.Default) { log.transcript(include) }
                        picker.launch("fieldkit-chat.txt")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        notice = if (pending == null) "Chat must be valid text under 1 MB. Try without sources."
                            else "Couldn’t open the file picker."
                        pending = null
                        working = false
                    }
                }
            }) { Text("Choose destination") }
        }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
