package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Closing the reader cancels delivery, but a provider or decompressor could still be busy.
private val originalRead = Mutex()

@Composable
internal fun SourceDialog(turn: Turn, books: LibraryModel, notes: List<Note>, close: () -> Unit) {
    val citations = remember(turn) { turn.citations() }
    var selected by remember(turn) { mutableIntStateOf(-1) }
    val citation = citations.getOrNull(selected)
    fun back() { if (citation == null) close() else selected = -1 }
    AlertDialog(onDismissRequest = ::back, containerColor = Panel,
        title = { Text(if (citation == null) "Saved evidence" else "Original [${selected + 1}]") },
        text = {
            if (citation == null) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(turn.reference, color = Violet)
                    citations.indices.forEach { i ->
                        OutlinedButton({ selected = i }, Modifier.fillMaxWidth()) { Text("Open original [${i + 1}]") }
                    }
                    if (citations.isEmpty()) Text("Saved text only. No original link was recorded.", color = Quiet)
                    SelectionContainer { Text(turn.excerpt) }
                }
            } else key(citation, books.files, books.linked, notes) {
                val sources = remember { books.sources() + localSources(notes, true) }
                val result by produceState<Original?>(null) {
                    value = originalRead.withLock {
                        withContext(Dispatchers.IO) { citation.open(sources) { ensureActive() } }
                    }
                }
                when (val current = result) {
                    null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is Original.Found -> OriginalReader(current)
                    else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (current == Original.Changed) "Source changed. The original no longer matches."
                            else "Source unavailable. Check Library, file access or storage.")
                        Text("Saved excerpt", color = Violet)
                        SelectionContainer { Text(citation.saved) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = ::back) { Text(if (citation == null) "Close" else "Back to saved text") } })
}

@Composable
private fun OriginalReader(source: Original.Found) {
    val ranges = remember(source) { source.body.readerRanges(source.highlight) }
    val focus = ranges.indexOfFirst { it.first == source.highlight.first }
    val list = rememberLazyListState(focus)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Matching text · from character ${source.highlight.first + 1}", color = Violet)
        LazyColumn(state = list) {
            itemsIndexed(ranges) { i, range ->
                val text = buildAnnotatedString {
                    append(source.body.substring(range))
                    if (i == focus) addStyle(SpanStyle(color = Ink, background = Violet), 0, source.highlight.last - range.first + 1)
                }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}
