package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

// Keep only bounded reader snapshots, never document handles or a second chat draft.
internal class PassageComparison {
    data class Pick(val original: Passage, val position: Int = 50)
    var picks by mutableStateOf(emptyList<Pick>())
        private set

    fun contains(item: Passage) = picks.any { it.original.links == item.links }

    fun add(item: Passage): Boolean {
        if (picks.size >= 3 || contains(item) || item.sourceCount != 1 || item.body.length !in 1..950 ||
            item.body.isBlank() || item.links.singleOrNull()?.length != item.body.length ||
            item.body.toByteArray().decodeToString() != item.body || decodeLinks(item.links.encodeLinks()) != item.links) return false
        picks = picks + Pick(item)
        return true
    }

    fun move(index: Int, percent: Int) {
        picks = picks.mapIndexed { i, pick -> if (i == index) pick.copy(position = percent.coerceIn(0, 100)) else pick }
    }

    fun remove(item: Passage) { picks = picks.filterNot { it.original == item } }
    fun clear() { picks = emptyList() }

    fun preview(): List<Passage> {
        if (picks.size < 2) return picks.map { it.original }
        // Give unused space from short excerpts to longer ones, preserving selection order.
        var remaining = sourceBudget(picks.size)
        val widths = IntArray(picks.size)
        picks.indices.sortedBy { picks[it].original.body.length }.forEachIndexed { rank, index ->
            widths[index] = minOf(picks[index].original.body.length, remaining / (picks.size - rank))
            remaining -= widths[index]
        }
        return picks.mapIndexed { i, (original, position) ->
            val body = original.body
            if (body.length == widths[i]) return@mapIndexed original
            var start = (body.length - widths[i]) * position / 100
            var end = start + widths[i]
            if (body[start].isLowSurrogate()) start++
            if (end < body.length && body[end].isLowSurrogate()) end--
            original.slice("${original.title} · excerpt +$start", start, end)
        }
    }

    fun packet(): Passage? {
        val parts = preview()
        return if (parts.size < 2 || parts.any { it.body.isBlank() }) null else numberedSources(parts)
    }

    fun attach(reviewed: Passage, sendToDraft: (Passage) -> String?): String? {
        if (reviewed != packet()) return "Selection changed. Review the passages again."
        val error = sendToDraft(reviewed)
        if (error == null) clear()
        return error
    }
}

@Composable
internal fun AddToComparison(tray: PassageComparison, item: Passage, added: () -> Unit = {}) {
    if (item.links.size != 1 || item.body.isBlank()) return
    val label = when {
        tray.contains(item) -> "Added to comparison"
        tray.picks.size == 3 -> "Comparison full"
        else -> null
    }
    var failed by remember(item) { mutableStateOf(false) }
    TextButton({
        failed = !tray.add(item)
        if (!failed) added()
    }, enabled = label == null) { Text(label ?: "Add to comparison") }
    if (failed && label == null) Text("Could not add this passage.")
}

@Composable
internal fun ComparisonBar(tray: PassageComparison, attach: (Passage) -> String?) {
    val picks = tray.picks
    if (picks.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth()) { Text("Review comparison · ${picks.size}/3") }
    if (!open) return
    val parts = tray.preview()
    val packet = tray.packet()
    var error by remember(picks) { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { open = false }, title = { Text("Compare passages") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Snapshots stay in memory even if originals change or are removed. Sending saves the shown excerpts in chat.")
            Text(if (picks.size == 1) "Go back and add another passage from any supported reader."
                else if (packet == null) "Move the slider away from blank text."
                else "${packet.body.length}/950 including numbers. Moving a slider changes the excerpt.", color = Quiet)
            TextButton({ tray.clear() }) { Text("Clear comparison") }
            picks.forEachIndexed { i, pick ->
                val part = parts[i]
                HorizontalDivider(color = Rule)
                Text("[${i + 1}] ${part.title}", color = Violet)
                if (part.body.length < pick.original.body.length) {
                    val label = "Excerpt ${i + 1} position"
                    Text("Earlier ↔ Later · ${pick.position}%")
                    Slider(pick.position.toFloat(), { if (tray.picks.getOrNull(i)?.original == pick.original) tray.move(i, it.roundToInt()) },
                        Modifier.semantics { contentDescription = label }, valueRange = 0f..100f)
                }
                Text(part.body.ifBlank { "Blank excerpt" })
                TextButton({ tray.remove(pick.original) }) { Text("Remove [${i + 1}]") }
            }
        }
    }, dismissButton = { TextButton({ open = false }) { Text("Back") } }, confirmButton = {
        if (packet != null) TextButton({ error = tray.attach(packet, attach) }) { Text("Attach to chat") }
    })
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, text = { Text(message) },
            confirmButton = { TextButton({ error = null }) { Text("OK") } })
    }
}
