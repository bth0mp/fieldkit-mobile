package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun EvidenceSheet(question: String, books: LibraryModel, notes: List<Note>?, hasModel: Boolean,
                          close: () -> Unit, selection: FileSelection? = null,
                          savePassages: ((Passage) -> Unit)? = null, ask: (Passage) -> Unit) {
    var includeNotes by remember(selection) { mutableStateOf(false) }
    val pdfs = books.pdfText.sources
    // A project searches only its chosen files, and PDFs cannot be among them.
    val files = remember(books.files, books.linked, pdfs) { books.sources() + if (selection == null) pdfs else emptyList() }
    val unsearched = if (selection == null) books.pdfText.unsearched else 0
    val parts = remember(question) { questionParts(question) }
    var query by remember(question, selection) { mutableStateOf(question) }
    // A new scope cancels the previous scan and immediately removes its choices.
    key(query, files, includeNotes, notes, selection, unsearched) {
        val result by produceState<Evidence?>(null) {
            value = withContext(Dispatchers.IO) {
                try {
                    if (selection != null) selection.search(query, files) { ensureActive() }
                    else retrieve(query, localSources(notes, includeNotes) + files) { ensureActive() }
                        .let { if (unsearched > 0) it.copy(limited = true) else it }
                } catch (e: CancellationException) { throw e }
                catch (_: OutOfMemoryError) { Evidence(emptyList(), 1, true) }
            }
        }
        val found = result
        var picks by remember { mutableStateOf(emptySet<Int>()) }
        val available = found?.matches.orEmpty()
        val selected = remember(found, picks, query, question) {
            found?.select(query, question, picks)
        }
        val preview = remember(selected, question) { selected?.snapshot(question, "") }
        var original by remember(selected) { mutableIntStateOf(-1) }
        if (preview != null && original >= 0) {
            SourceDialog(preview, books, notes, notesApply = selection == null, initial = original) { original = -1 }
        } else AlertDialog(onDismissRequest = close, containerColor = Panel,
            title = { Text(if (selection == null) "Ask library" else "Ask project files") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(question, color = Violet, fontWeight = FontWeight.Medium)
                    if (query != question) {
                        Text("Searching only: $query. The full question stays with your excerpts.")
                        TextButton({ query = question }) { Text("Search full question") }
                    }
                    if (parts.isNotEmpty() && found != null && available.isEmpty()) {
                        Text("Search a part separately", color = Quiet)
                        parts.filterNot { it == query }.forEach { part ->
                            OutlinedButton({ query = part }) { Text(part) }
                        }
                    }
                    if (selection == null && books.searchFiles != null) Text("Ask library searches across files, not just your Library selection.", color = Quiet)
                    if (selection != null) Text("Only the ${selection.versions.size} selected project file(s). Attach to your draft, then send separately.", color = Quiet)
                    else if (!notes.isNullOrEmpty()) Row(Modifier.fillMaxWidth().toggleable(includeNotes, role = Role.Checkbox) { includeNotes = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(includeNotes, onCheckedChange = null)
                        Text("Include my notes", Modifier.padding(start = 10.dp))
                    }
                    // Ask project files searches the selected files only, so it says nothing about notes.
                    noteSourcesNotice(notes, selection == null)?.let { Text(it, color = Quiet) }
                    unsearchedNotice(books.pdfText.supported, unsearched)?.let { Text(it, color = Quiet) }
                    when {
                        found == null -> {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text("Searching guides, files, PDFs and Kiwix archives…")
                        }
                        selection != null && found.unavailable > 0 -> {
                            Text("Search stopped. A project file changed or couldn’t be read. Check access and save the versions you want to use.", color = Violet)
                        }
                        available.isEmpty() -> {
                            Text(when {
                                found.limited || found.unavailable > 0 || query != question -> "Partial search · no selectable passage in checked material"
                                found.suggestions.isNotEmpty() -> "No strong match"
                                else -> "Not found in the selected material"
                            }, fontWeight = FontWeight.SemiBold)
                            val closest = found.suggestions.firstOrNull { !it.contents }
                            val shorter = remember(found, query) { shorterQuestion(query, closest) }
                            if (shorter != null && closest != null) {
                                val absent = missingQuestionWords(query, listOf(closest.body))
                                Text("The closest passage does not say: ${absent.joinToString()}.")
                                OutlinedButton({ query = shorter }, Modifier.fillMaxWidth()) { Text("Search only: $shorter") }
                            } else Text("Try fewer words or index article text in Library. Unindexed archives use titles first. Nothing was sent to the model.")
                        }
                        else -> {
                            Text("Choose passages to save with this chat. A topic match may just point to another article. Review the exact text below.", color = Quiet)
                            available.forEachIndexed { i, passage ->
                                val checked = i in picks
                                Surface(color = if (checked) Soft else Ink, shape = TopoShape) {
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
                    if (found?.limited == true) Text("Limited search · some material or results may be missing. Narrow your question or check article indexing.", color = Quiet)
                    if (preview != null && selected != null) {
                        Text("Passages only · no generation", color = Violet)
                        PassageCards(preview, if (selection == null) books.comparison else null) { original = it }
                        if (savePassages != null) {
                            Text("Save the question and exact excerpts in a new chat, without a model. Review comparisons in Library.", color = Quiet)
                            Button({ savePassages(selected) }, Modifier.fillMaxWidth()) { Text("Save passages only") }
                            if (!hasModel) Text("Explaining requires choosing a local model.", color = Quiet)
                        }
                    }
                }
            },
            confirmButton = {
                if (available.isNotEmpty()) Button(enabled = selected != null &&
                    (selection != null || preview?.review()?.stop == null), onClick = { selected?.let(ask) }) {
                    Text(if (selection != null) "Attach to draft" else "Explain with model")
                } else TextButton(onClick = close) {
                    Text(if (found == null) "Cancel" else if (selection != null) "Back to files" else "Edit question")
                }
            },
            dismissButton = { if (available.isNotEmpty()) TextButton(onClick = close) { Text("Cancel") } })
    }
}
