package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
            else "Save searchable words and article locations on this phone. Large archives take time, storage and battery. The screen stays on while the index is built. Leaving the app or locking the phone pauses it, and you can resume when you come back. The original stays unchanged.") },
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
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("${count.percent}% of the title list checked" + (count.left?.let { " · $it" } ?: ""))
                Text("${count.articles} articles processed. The screen stays on. Leaving the app or locking the phone pauses the build. Resume then continues from the last saved batch.")
            } }, confirmButton = { TextButton({ stopping = true; vm.pauseIndex() }, enabled = !stopping) { Text("Pause") } })
    }
    if (hasIndex) FilterChip(selected = vm.titlesOnly, onClick = { vm.titlesOnly = !vm.titlesOnly },
        label = { Text("Titles only · paged") })
    val combined = hasIndex && !vm.titlesOnly
    Find(vm.articleQuery, if (combined) "Search titles and article text" else "Search article titles") {
        if (it.trim() != vm.articleQuery.trim()) vm.archivePages.reset()
        vm.articleQuery = it
        vm.titlePosition = TitlePosition()
    }
    if (vm.articleQuery.length > 950) {
        Text("Use 950 characters or fewer.", color = Quiet)
        return
    }
    val q = vm.articleQuery.trim()
    if (combined && q.isNotEmpty()) {
        val source = remember(archive, vm.status) { vm.activeSource() }
        val load = shelfLoad(vm.archivePages, listOf(source), q)
        val result = load.result
        LazyColumn(Modifier.weight(1f)) {
            item { ShelfControls(load, !vm.busy) }
            if (result == null) return@LazyColumn
            if (!result.limited && result.hits.isEmpty() && load.position.cursor == ShelfCursor()) {
                item { Text("No matching title or whole-word phrase.", color = Quiet) }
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
        key(archive, q, vm.titlePosition) { TitleResults(vm, archive, q, vm.titlePosition) }
    }
}

internal data class TitlePosition(val first: Int = 0, val edition: String? = null,
                                  val history: List<Int> = emptyList(), val row: Int = 0) {
    fun next(page: Archive.TitlePage): TitlePosition {
        require(page.first == first && page.more && (edition == null || edition == page.edition))
        return TitlePosition(page.through, page.edition, (history + first).takeLast(100))
    }

    fun previous() = TitlePosition(history.last(), edition, history.dropLast(1))
}

@Composable
private fun ColumnScope.TitleResults(vm: LibraryModel, archive: Archive, query: String, position: TitlePosition) {
    var result by remember { mutableStateOf<Archive.TitlePage?>(null) }
    var stopped by remember { mutableStateOf<String?>(null) }
    if (stopped == null) {
        LaunchedEffect(Unit) {
            if (query.isNotEmpty() && position.first == 0) delay(300)
            try {
                val loaded = withContext(Dispatchers.IO) {
                    archive.titlePage(query, position.first, position.edition) { ensureActive() }
                }
                if (stopped == null) result = loaded
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { stopped = "Search incomplete. Check access or reopen a changed archive." }
            catch (_: OutOfMemoryError) { stopped = "Not enough memory. Close other apps and retry." }
        }
    }
    val page = result
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        if (position.first > 0) TextButton({ vm.titlePosition = TitlePosition() }) { Text("First") }
        if (position.history.isNotEmpty()) TextButton({ vm.titlePosition = position.previous() }) { Text("Previous") }
        when {
            stopped != null -> TextButton({ stopped = null }) { Text("Retry") }
            page == null -> TextButton({ if (result == null) stopped = "Search stopped." }) { Text("Cancel") }
            page.more -> TextButton({ vm.titlePosition = position.next(page) }) { Text("Next") }
        }
    }
    if (page == null) {
        stopped?.let { Text(it, color = Violet) } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    val status = if (page.more) "More to check" else "End of directory"
    Text("Entries ${page.first + 1}–${page.through} of ${page.total} · $status", color = Quiet, fontSize = 13.sp)
    LazyColumn(Modifier.weight(1f), state = rememberLazyListState(position.row)) {
        if (page.hits.isEmpty()) item { Text("No matching supported titles in this range.") }
        itemsIndexed(page.hits) { index, entry ->
            Text(entry.label, Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !vm.busy) {
                vm.article(entry, position.copy(edition = page.edition, row = index))
            }.padding(vertical = 15.dp))
            HorizontalDivider(color = Rule)
        }
    }
}