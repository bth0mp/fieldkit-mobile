package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

// Downloads and index builds run only while the app is on screen (docs/phase-13.md). Two things follow.
// The screen stays on while the app works, so the screen timeout cannot end the work. And when leaving
// the app did pause something, the next visit says so and offers to resume. Nothing restarts by itself.

// The rest of a download batch, the interrupted file first.
internal data class LeftDownload(val files: List<LocalModel>, val activate: Boolean)

internal fun leftLines(download: String?, index: String?, guide: String? = null): List<String> = buildList {
    if (download != null) add("Download paused: $download. The part already saved is kept.")
    if (guide != null) add("Download paused: $guide. The part already saved is kept.")
    if (index != null) add("Index build paused: $index. The articles already indexed are kept.")
    if (isNotEmpty()) add("Downloads and index builds run only while Fieldkit is on screen. The screen stays on " +
        "while one runs. Leaving the app or locking the phone pauses it.")
}

// Counts who is holding the screen on, per window view. take is true for the first holder, release for the last.
internal class ScreenHolds<K> {
    private val counts = java.util.WeakHashMap<K, Int>()

    fun take(key: K): Boolean {
        val held = counts[key] ?: 0
        counts[key] = held + 1
        return held == 0
    }

    fun release(key: K): Boolean {
        val left = (counts[key] ?: 1) - 1
        if (left > 0) counts[key] = left else counts.remove(key)
        return left <= 0
    }
}

private val screenHolds = ScreenHolds<android.view.View>()

// The page and a panel on it may both hold the screen. Main thread only, like every composition effect.
@Composable
internal fun KeepScreenOn(active: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, active) {
        if (active && screenHolds.take(view)) view.keepScreenOn = true
        onDispose { if (active && screenHolds.release(view)) view.keepScreenOn = false }
    }
}

@Composable
internal fun LeftWorkNotice(chat: ChatModel, books: LibraryModel) {
    val download = chat.leftDownload
    val index = books.leftIndex
    val guide = books.downloads.left
    val lines = leftLines(download?.files?.firstOrNull()?.name, index, guide?.title)
    if (lines.isEmpty()) return
    val ready = (download == null || chat.transferIdle) && (index == null || books.canResumeIndex) &&
        (guide == null || books.downloads.current == null)
    fun close() { chat.dismissLeft(); books.dismissLeftIndex(); books.downloads.dismissLeft() }
    AlertDialog(onDismissRequest = ::close, title = { Text("Paused while the app was off screen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEach { Text(it) }
                if (!ready) Text("Resume is available when the current task has ended.", color = Quiet)
            }
        },
        confirmButton = {
            TextButton({ chat.resumeLeft(); books.resumeLeftIndex(); books.downloads.resumeLeft() }, enabled = ready) { Text("Resume") }
        },
        dismissButton = { TextButton(::close) { Text("Not now") } })
}
