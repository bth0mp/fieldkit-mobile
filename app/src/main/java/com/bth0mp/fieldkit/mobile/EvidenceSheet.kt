package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun EvidenceSheet(question: String, books: LibraryModel, notes: List<Note>, hasModel: Boolean,
                          close: () -> Unit, ask: (Passage) -> Unit) {
    var includeNotes by remember { mutableStateOf(false) }
    val files = remember(books.files, books.linked) { books.sources() }
    // A new scope cancels the previous scan and immediately removes its choices.
    key(question, files, includeNotes, notes) {
        val sources = remember { localSources(notes, includeNotes) + files }
        val result by produceState<Evidence?>(null) {
            value = withContext(Dispatchers.IO) { retrieve(question, sources) { ensureActive() } }
        }
        val found = result
        var index by remember { mutableIntStateOf(0) }
        val selected = found?.matches?.getOrNull(index)
        AlertDialog(onDismissRequest = close, containerColor = Panel,
            title = { Text("Ask library") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(question, color = Violet, fontWeight = FontWeight.Medium)
                    if (notes.isNotEmpty()) Row(Modifier.fillMaxWidth().toggleable(includeNotes, role = Role.Checkbox) { includeNotes = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(includeNotes, onCheckedChange = null)
                        Text("Include my notes", Modifier.padding(start = 10.dp))
                    }
                    when {
                        found == null -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Searching guides, files and Kiwix archives…")
                        }
                        selected == null -> {
                            Text("No matching passage", fontWeight = FontWeight.SemiBold)
                            Text("Try fewer words or index article text in Library. Unindexed archives use titles first. Nothing was sent to the model.")
                        }
                        else -> {
                            Text("Check the match. Only the selected passage goes into your new chat and stays in its history.", color = Quiet)
                            found.matches.forEachIndexed { i, passage ->
                                Surface(color = if (i == index) Soft else Ink, shape = RoundedCornerShape(14.dp)) {
                                    Row(Modifier.fillMaxWidth().selectable(i == index, role = Role.RadioButton) { index = i }
                                        .padding(12.dp).heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(i == index, onClick = null)
                                        Text(passage.title, Modifier.padding(start = 10.dp), color = Violet)
                                    }
                                }
                            }
                        }
                    }
                    if (found != null && found.unavailable > 0) Text("Couldn’t read ${found.unavailable} file(s) or article(s).", color = Violet)
                    if (found?.limited == true) Text("Limited results. Narrow your question to try another match.", color = Quiet)
                    if (selected != null) Text(selected.body, color = LocalContentColor.current, lineHeight = 21.sp)
                }
            },
            confirmButton = {
                if (selected != null) Button(onClick = { ask(selected) }) { Text(if (hasModel) "Ask with source" else "Choose model") }
                else TextButton(onClick = close) { Text(if (found == null) "Cancel" else "Edit question") }
            },
            dismissButton = { if (selected != null) TextButton(onClick = close) { Text("Cancel") } })
    }
}
