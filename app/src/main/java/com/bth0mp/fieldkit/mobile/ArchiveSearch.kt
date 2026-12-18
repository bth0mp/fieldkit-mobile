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
    val hasIndex = vm.status != "Titles only"
    var confirm by remember(archive) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(vm.status, Modifier.weight(1f), color = Quiet, fontSize = 13.sp)
        TextButton({ confirm = true }, enabled = !vm.busy) {
            Text(if (hasIndex) "Remove index" else "Index article text")
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(if (hasIndex) "Remove search index?" else "Search inside articles?") },
        text = { Text(if (hasIndex) "You can still browse titles and read articles. The ZIM file won’t change."
            else "Save searchable words and article locations on this phone for Library and Ask library. The original stays unchanged. Large archives can take time, storage and battery. Keep the app open and plug in if possible.") },
        confirmButton = { TextButton({ confirm = false; vm.updateIndex(hasIndex) }) {
            Text(if (hasIndex) "Remove" else "Build index")
        } }, dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
    vm.indexing?.let { count ->
        AlertDialog(onDismissRequest = {}, title = { Text("Indexing article text") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("$count articles processed. Keep the app open. Cancelling discards this work.")
            } }, confirmButton = { TextButton(vm::cancelIndex) { Text("Cancel") } })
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