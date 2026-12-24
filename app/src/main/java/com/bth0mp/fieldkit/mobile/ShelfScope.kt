package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

// A session filter, not a project version pin. Only an explicit null means all files.
internal class ShelfScope(files: List<ShelfSource>, private val picks: Set<String>?) {
    val choices = files.groupBy { it.identity }
    val blocked = picks != null && (picks.isEmpty() || picks.any { choices[it]?.size != 1 })
    val sources = when {
        blocked -> emptyList()
        picks == null -> files
        else -> files.filter { it.identity in picks }
    }
    val includeNotes = picks == null

    // When the field is clear the shelf is for management, not search results.
    fun shows(identity: String, term: String) = term.isEmpty() || picks == null || (!blocked && identity in picks)
}

internal val ShelfSource.shelfLabel: String get() {
    val kind = if (identity.startsWith("link:")) "Linked" else if (identity.startsWith("pdf:")) "PDF" else "Copy"
    return "$kind · ${projectKey.take(8)}"
}

@Composable
internal fun ShelfPicker(scope: ShelfScope, initial: Set<String>?, close: () -> Unit, apply: (Set<String>) -> Unit) {
    var picks by remember { mutableStateOf(initial.orEmpty()) }
    val choices = scope.choices
    val valid = picks.isNotEmpty() && picks.all { choices[it]?.size == 1 }
    val rows = remember(choices, initial) { (initial.orEmpty() - choices.keys).toList() + choices.keys }
    AlertDialog(onDismissRequest = close, containerColor = Panel,
        title = { Text("Choose search files") }, text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text("Library searches only these files this session. Notes are excluded. Ask library and project search are separate.")
                    if (!valid && picks.isNotEmpty()) Text("Uncheck missing or duplicate files.", color = Violet)
                    TextButton({ picks = emptySet() }, enabled = picks.isNotEmpty()) { Text("Clear selection") }
                }
                items(rows) { id ->
                    val file = choices[id]?.singleOrNull()
                    val checked = id in picks
                    val enabled = checked || file != null
                    Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                        picks = if (it) picks + id else picks - id
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, enabled = enabled)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(file?.name ?: "Missing or duplicate")
                            Text(file?.shelfLabel ?: fingerprint(id).take(8), color = Quiet)
                        }
                    }
                }
            }
        }, confirmButton = {
            Button({ apply(picks) }, enabled = valid) { Text("Use selected (${picks.size})") }
        }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
