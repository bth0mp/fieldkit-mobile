package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
                          close: () -> Unit, selection: FileSelection? = null, ask: (Passage) -> Unit) {
    var includeNotes by remember(selection) { mutableStateOf(false) }
    val files = remember(books.files, books.linked) { books.sources() }
    // A new scope cancels the previous scan and immediately removes its choices.
    key(question, files, includeNotes, notes, selection) {
        val result by produceState<Evidence?>(null) {
            value = withContext(Dispatchers.IO) {
                if (selection != null) selection.search(question, files) { ensureActive() }
                else retrieve(question, localSources(notes, includeNotes) + files) { ensureActive() }
            }
        }
        val found = result
        var picks by remember { mutableStateOf(emptySet<Int>()) }
        val available = found?.matches.orEmpty()
        val selected = remember(available, picks) { chooseSources(question, available, picks) }
        AlertDialog(onDismissRequest = close, containerColor = Panel,
            title = { Text(if (selection == null) "Ask library" else "Ask project files") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(question, color = Violet, fontWeight = FontWeight.Medium)
                    if (selection == null && books.searchFiles != null) Text("Ask library searches across files, not just your Library selection.", color = Quiet)
                    if (selection != null) Text("Only the ${selection.versions.size} selected project file(s). Attach to your draft, then send separately.", color = Quiet)
                    else if (notes.isNotEmpty()) Row(Modifier.fillMaxWidth().toggleable(includeNotes, role = Role.Checkbox) { includeNotes = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(includeNotes, onCheckedChange = null)
                        Text("Include my notes", Modifier.padding(start = 10.dp))
                    }
                    when {
                        found == null -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Searching guides, files and Kiwix archives…")
                        }
                        selection != null && found.unavailable > 0 -> {
                            Text("Search stopped. A project file changed or couldn’t be read. Check access and save the versions you want to use.", color = Violet)
                        }
                        available.isEmpty() -> {
                            Text(when {
                                found.limited || found.unavailable > 0 -> "Incomplete search · no selectable passage yet"
                                found.suggestions.isNotEmpty() -> "No strong match"
                                else -> "No matching passage"
                            }, fontWeight = FontWeight.SemiBold)
                            Text("Try fewer words or index article text in Library. Unindexed archives use titles first. Nothing was sent to the model.")
                        }
                        else -> {
                            Text("Choose passages to save with this chat. A topic match may just point to another article. Review the exact text below.", color = Quiet)
                            available.forEachIndexed { i, passage ->
                                val checked = i in picks
                                Surface(color = if (checked) Soft else Ink, shape = RoundedCornerShape(14.dp)) {
                                    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                                        picks = if (it) picks + i else picks - i
                                    }.padding(12.dp).heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Checkbox(checked, onCheckedChange = null)
                                        Text(passage.title, Modifier.padding(start = 10.dp), color = Violet)
                                    }
                                }
                            }
                            if (selected == null) Text(if (picks.isEmpty()) "Select at least one passage."
                                else "The matches are too far apart to fit. Select fewer passages.", color = Violet)
                        }
                    }
                    if (!found?.suggestions.isNullOrEmpty()) {
                        Text("Suggestions only · incomplete coverage, references or negative wording. Not selectable as evidence.", color = Quiet)
                        found?.suggestions?.forEach { suggestion ->
                            Text(suggestion.title, color = Violet)
                            Text(suggestion.body, fontSize = 14.sp)
                        }
                    }
                    if (found != null && found.unavailable > 0) Text("Couldn’t read ${found.unavailable} file(s) or article(s).", color = Violet)
                    if (found?.limited == true) Text("Limited results. Narrow your question to try another match.", color = Quiet)
                    if (selected != null) {
                        if (selected.sourceCount > 1) {
                            HorizontalDivider(color = Rule)
                            Text(selected.title, color = Violet, fontWeight = FontWeight.Medium)
                        }
                        Text(selected.body, color = LocalContentColor.current, lineHeight = 21.sp)
                    }
                }
            },
            confirmButton = {
                if (available.isNotEmpty()) Button(enabled = selected != null, onClick = { selected?.let(ask) }) {
                    Text(when {
                        selection != null -> "Attach to draft"
                        !hasModel -> "Choose model"
                        picks.size > 1 -> "Ask with ${picks.size} sources"
                        else -> "Ask with source"
                    })
                } else TextButton(onClick = close) {
                    Text(if (found == null) "Cancel" else if (selection != null) "Back to files" else "Edit question")
                }
            },
            dismissButton = { if (available.isNotEmpty()) TextButton(onClick = close) { Text("Cancel") } })
    }
}