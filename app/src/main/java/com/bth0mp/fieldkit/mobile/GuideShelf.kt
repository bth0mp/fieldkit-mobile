package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

// The "Get guides" page inside Library. The query, category and place are held by the caller,
// so they are still there on the way back from the PDF reader.
@Composable
internal fun ColumnScope.GuideShelf(downloads: GuideDownloads, query: String, setQuery: (String) -> Unit,
                                    category: String?, setCategory: (String?) -> Unit, list: LazyListState,
                                    read: (PdfBook) -> Unit, close: () -> Unit) {
    BackHandler { close() }
    // A copy may have been removed in the PDF reader since the last visit.
    LaunchedEffect(Unit) { downloads.refresh() }
    val guides = downloads.guides
    val results = remember(guides, query, category) { findGuides(guides, query, category) }
    val categories = remember(guides) { guides.map { it.category }.distinct().sorted() }
    var choosing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Action(Mark.Back, "Back") { close() }
        Text("Get guides", style = MaterialTheme.typography.titleLarge)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Text("Nothing is contacted until you tap Download. Then only the site named on that guide is contacted, " +
                "and it sees this phone’s internet address.", color = Quiet)
            Text("Old editions may be out of date. Medical guides do not replace professional care.",
                Modifier.padding(vertical = 8.dp), color = Quiet)
            downloads.problem?.takeIf { it.id == null }?.let { Text(it.text, color = Violet) }
            Find(query, "Search title, publisher or subject") { setQuery(it.take(80)) }
            Box {
                TextButton({ choosing = true }) { Text("${category ?: "All categories"} ▾") }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    DropdownMenuItem(text = { Text("All categories") }, onClick = { setCategory(null); choosing = false })
                    categories.forEach { name ->
                        DropdownMenuItem(text = { Text(name) }, onClick = { setCategory(name); choosing = false })
                    }
                }
            }
            Text(if (results.size == 1) "1 guide" else "${results.size} guides", color = Quiet, fontSize = 13.sp)
            DownloadAll(downloads, results)
            if (results.isEmpty() && guides.isNotEmpty()) {
                Text("No guides match. Try fewer words.")
                TextButton({ setQuery(""); setCategory(null) }) { Text("Show all guides") }
            }
        }
        items(results, key = { it.id }) { guide -> GuideRow(downloads, guide, read) }
    }
}

// For the guides on show: everything, one category or a search.
@Composable
private fun DownloadAll(downloads: GuideDownloads, results: List<Guide>) {
    var asking by remember { mutableStateOf(false) }
    val missing = results.filter { it.id !in downloads.onPhone }
    val size = megabyteLabel(missing.sumOf { it.bytes })
    if (downloads.batch > 0 && downloads.current != null) {
        Text("Guide ${downloads.batch - downloads.queue.size} of ${downloads.batch} · ${downloads.current?.title}", color = Violet)
        TextButton(downloads::pause, Modifier.heightIn(min = 48.dp), enabled = !downloads.pausing) { Text("Pause all") }
    } else if (missing.size > 1) OutlinedButton({ asking = true }, Modifier.padding(vertical = 8.dp).heightIn(min = 48.dp), enabled = downloads.current == null) {
        Text("Download all ${missing.size} · $size")
    }
    if (asking) AlertDialog(onDismissRequest = { asking = false }, title = { Text("Download ${missing.size} guides?") },
        text = {
            Text("$size in total, one at a time while Fieldkit is on screen. Contacts: " +
                "${missing.map { it.host }.distinct().joinToString(limit = 6)}. Leaving the app pauses the download.",
                Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = { TextButton({ asking = false; downloads.startAll(missing) }) { Text("Download") } },
        dismissButton = { TextButton({ asking = false }) { Text("Cancel") } })
}

@Composable
private fun GuideRow(downloads: GuideDownloads, guide: Guide, read: (PdfBook) -> Unit) {
    HorizontalDivider(color = Rule)
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(guide.title)
        Text(guide.details, color = Quiet, fontSize = 13.sp)
        Text("From ${guide.host}", color = Quiet, fontSize = 13.sp)
        if (guide.scan) Text("Scanned pages, text can't be searched", color = Quiet, fontSize = 13.sp)
        downloads.problem?.takeIf { it.id == guide.id }?.let {
            Text(it.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Violet, fontSize = 14.sp)
        }
        val book = downloads.onPhone[guide.id]
        val running = downloads.current?.id == guide.id
        val part = downloads.saved[guide.id]
        val idle = downloads.current == null
        if (running) {
            LinearProgressIndicator({ downloads.percent / 100f }, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(transferStatus(downloads.percent, downloads.pausing), Modifier.weight(1f))
                GuideAction("Pause", "Pause ${guide.title}", !downloads.pausing) { downloads.pause() }
            }
        } else Row {
            when {
                book != null -> GuideAction("Open", "Open ${guide.title}") { read(book) }
                part != null -> {
                    GuideAction("Resume", "Resume ${guide.title}", idle) { downloads.start(guide) }
                    GuideAction("Discard", "Discard the saved part of ${guide.title}") { downloads.discard(guide) }
                }
                else -> GuideAction("Download", "Download ${guide.title}", idle) { downloads.start(guide) }
            }
        }
    }
}

// Every row has the same words on its buttons, so TalkBack is told which guide each one is for.
@Composable
private fun GuideAction(label: String, description: String, enabled: Boolean = true, act: () -> Unit) {
    TextButton(act, Modifier.heightIn(min = 48.dp).semantics { contentDescription = description }, enabled = enabled) {
        Text(label)
    }
}

// Drawn over every page: a download resumed from the paused notice can ask from anywhere.
@Composable
internal fun GuideMeteredQuestion(downloads: GuideDownloads) {
    val guide = downloads.ask ?: return
    AlertDialog(onDismissRequest = downloads::cancelMetered, title = { Text("Mobile data") },
        text = { Text("This connection is metered, so it may cost money. " +
            if (downloads.queue.isEmpty()) "${guide.title} is ${guide.size}."
            else "${downloads.queue.size + 1} guides, ${megabyteLabel(guide.bytes + downloads.queue.sumOf { it.bytes })} in total.") },
        confirmButton = { TextButton({ downloads.allowMetered() }) { Text("Download anyway") } },
        dismissButton = { TextButton(downloads::cancelMetered) { Text("Cancel") } })
}
