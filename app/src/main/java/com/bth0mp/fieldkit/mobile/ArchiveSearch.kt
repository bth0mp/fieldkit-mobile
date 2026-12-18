package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
internal fun ColumnScope.ArchiveSearch(vm: LibraryModel, archive: Archive) {
    val state = vm.status
    val hasIndex = state.stage == IndexStage.Ready
    val paused = state.stage == IndexStage.Paused
    val removable = state.stage != IndexStage.Empty
    var confirm by remember(archive, state) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(state.message, Modifier.weight(1f), color = Quiet, fontSize = 13.sp)
        TextButton({ confirm = true }, enabled = !vm.busy) {
            Text(when {
                paused -> "Discard"
                removable -> "Remove index"
                else -> "Index article text"
            })
        }
    }
    if (paused) {
        Button({ vm.updateIndex(false) }, Modifier.fillMaxWidth().padding(bottom = 12.dp), enabled = !vm.busy) {
            Text("Resume indexing")
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(when {
            paused -> "Discard saved progress?"
            removable -> "Remove search index?"
            else -> "Search inside articles?"
        }) },
        text = { Text(if (removable) "You can still browse titles and read articles. The ZIM file won’t change."
            else "Save searchable words and article locations on this phone. Large archives take time, storage and battery. Keep the app open or pause and come back later. The original stays unchanged.") },
        confirmButton = { TextButton({ confirm = false; vm.updateIndex(removable) }) {
            Text(when {
                paused -> "Discard progress"
                removable -> "Remove"
                else -> "Build index"
            })
        } }, dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    vm.indexing?.let { count ->
        var stopping by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = {}, title = { Text(if (stopping) "Saving progress…" else "Indexing article text") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("$count articles processed. Pause to keep your progress and finish later.")
            } }, confirmButton = { TextButton({ stopping = true; vm.pauseIndex() }, enabled = !stopping) { Text("Pause") } })
    }
    Find(vm.articleQuery, if (hasIndex) "Search titles and article text" else "Search article titles") { vm.articleQuery = it }
    val q = vm.articleQuery.trim()
    if (hasIndex && q.isNotEmpty()) {
        if (q.length > 950) {
            Text("Use 950 characters or fewer.", color = Quiet)
            return
        }
        val source = remember(archive, vm.status) { vm.activeSource() }
        val result = key(q, source) {
            produceState<ShelfResult?>(null) {
                delay(300)
                value = withContext(Dispatchers.IO) { searchShelf(listOf(source), q) { ensureActive() } }
            }.value
        }
        if (result == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                when {
                    result.unavailable.isNotEmpty() -> Text("Search incomplete. Check archive access or rebuild the index.", color = Violet)
                    result.limited -> Text("Partial results. Try a more specific phrase.", color = Quiet)
                    result.hits.isEmpty() -> Text("No matching title or whole-word phrase.", color = Quiet)
                    else -> Text("Titles and article text", color = Quiet, fontSize = 13.sp)
                }
            }
            items(result.hits) { hit ->
                Column(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.open(hit) }.padding(vertical = 15.dp)) {
                    Text(hit.label)
                    hit.preview?.let { Text(it, Modifier.padding(top = 4.dp), color = Quiet, fontSize = 14.sp,
                        maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
                HorizontalDivider(color = Rule)
            }
        }
    } else {
        val entries = remember(archive, vm.articleQuery) { archive.lookup(vm.articleQuery) }
        Text(if (archive.partial) "First 30,000 entries only · Up to 80 results" else "Article titles · Up to 80 results", color = Quiet, fontSize = 13.sp)
        LazyColumn(Modifier.weight(1f)) {
            if (entries.isEmpty()) item { Text("No matching titles in the index.") }
            items(entries) { entry ->
                Text(entry.name, Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.article(entry) }.padding(vertical = 15.dp))
                HorizontalDivider(color = Rule)
            }
        }
    }
}