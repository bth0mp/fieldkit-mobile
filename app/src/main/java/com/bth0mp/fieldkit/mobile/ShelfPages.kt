package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.*

// Retain just the navigation position across reader visits, not open files or result bodies.
internal class ShelfPages {
    private var query = ""
    private var ids = emptyList<String>()
    private var position = ShelfPosition()

    fun reset() { position = ShelfPosition() }

    fun restore(term: String, files: List<ShelfSource>): ShelfPosition {
        val current = files.map { it.identity }
        if (term != query || current != ids) {
            query = term
            ids = current
            position = ShelfPosition()
        }
        return position
    }
}

internal class ShelfPosition {
    var cursor by mutableStateOf(ShelfCursor())
        private set
    private var history by mutableStateOf(emptyList<ShelfCursor>())
    val previous get() = history.lastOrNull()
    fun back() {
        cursor = previous ?: return
        history = history.dropLast(1)
    }
    fun forward(next: ShelfCursor) {
        history = (history + cursor).takeLast(16)
        cursor = next
    }
    fun first() {
        cursor = ShelfCursor()
        history = emptyList()
    }
}

internal class ShelfLoad(val position: ShelfPosition, val files: List<ShelfSource>) {
    var result by mutableStateOf<ShelfResult?>(null)
    var stopped by mutableStateOf<String?>(null)
    var attempt by mutableIntStateOf(0)
}

@Composable
internal fun shelfLoad(pages: ShelfPages, files: List<ShelfSource>, query: String): ShelfLoad {
    val position = remember(files, query) { pages.restore(query, files) }
    val cursor = position.cursor
    val load = remember(position, files, cursor) { ShelfLoad(position, files) }
    if (load.stopped == null) LaunchedEffect(load, load.attempt) {
        load.result = null
        if (cursor == ShelfCursor()) delay(350)
        try {
            val page = withContext(Dispatchers.IO) { shelfPage(files, query, cursor) { ensureActive() } }
            if (load.stopped == null) load.result = page
        } catch (e: CancellationException) {
            ensureActive()
            load.stopped = "Search stopped. This page is unchecked."
        } catch (_: OutOfMemoryError) { load.stopped = "Not enough memory to search this page." }
        catch (_: Exception) { load.stopped = "Search incomplete. Check file access." }
    }
    return load
}

@Composable
internal fun ShelfControls(load: ShelfLoad, enabled: Boolean) {
    val page = load.result
    val position = load.position
    val cursor = position.cursor
    Column {
        if (cursor != ShelfCursor()) {
            Row {
                TextButton(position::first, enabled = enabled) { Text("First") }
                if (position.previous != null) TextButton(position::back, enabled = enabled) { Text("Previous") }
            }
            Text("Continuing at file ${cursor.file + 1}" + if (cursor.after > 0) " after article ${cursor.after}" else "", color = Quiet)
        }
        val stop = load.stopped
        val first = if (cursor.after > 0) "from article ${cursor.after + 1}" else "from the beginning"
        val range = "File ${cursor.file + 1} of ${load.files.size} · ${load.files[cursor.file].name} · $first"
        when {
            stop != null -> {
                Text(stop, color = Violet)
                Text("Unchecked: $range and any later files.", color = Quiet)
            }
            page == null -> {
                Text(range, color = Quiet)
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton({ if (load.result == null) load.stopped = "Search stopped. This page is unchecked." }) { Text("Cancel search") }
            }
            else -> {
                page.unavailable.forEach { Text("Incomplete: $it. Check access or rebuild the index.", color = Violet) }
                page.gaps.forEach { Text("Partial · $it", color = Quiet) }
                page.next?.let { next ->
                    val remaining = if (next.after > 0) " after article ${next.after}" else ""
                    val later = if (next.file < load.files.lastIndex) "; then files ${next.file + 2}–${load.files.size}" else ""
                    Text("Still to check: ${next.file + 1}. ${load.files[next.file].name}$remaining$later", color = Quiet)
                    TextButton({ position.forward(next) }, enabled = enabled) { Text("Next results") }
                }
                if (cursor != ShelfCursor() && page.next == null) Text("End of search pages", color = Quiet)
            }
        }
        if (stop != null || page?.unavailable?.isNotEmpty() == true || page?.gaps?.isNotEmpty() == true) {
            TextButton({ load.stopped = null; load.attempt++ }, enabled = enabled) { Text("Retry search") }
        }
    }
}
