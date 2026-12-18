package com.bth0mp.fieldkit.mobile

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class TripItem(val name: String, val packed: Boolean = false)

private fun validName(name: String) = name.isNotBlank() && name.length <= 120 && name.none { it.isISOControl() }

internal data class TripList(val items: List<TripItem> = emptyList()) {
    fun add(name: String) = if (validName(name)) TripList(items + TripItem(name.trim())) else this

    fun rename(index: Int, name: String) = if (!validName(name)) this else TripList(items.mapIndexed { i, item ->
        if (i == index) item.copy(name = name.trim()) else item
    })

    fun toggle(index: Int) = TripList(items.mapIndexed { i, item ->
        if (i == index) item.copy(packed = !item.packed) else item
    })

    fun remove(index: Int) = TripList(items.filterIndexed { i, _ -> i != index })
    fun clear(confirmed: Boolean) = if (confirmed) TripList() else this

    // One flag and a single-line name per row. Keep duplicate items in insertion order.
    fun encode() = items.joinToString("\n") { (if (it.packed) "1" else "0") + it.name }

    companion object {
        fun decode(text: String) = TripList(text.lineSequence().mapNotNull { row ->
            val name = row.drop(1)
            if (validName(name) && row.first() in "01") TripItem(name, row.first() == '1') else null
        }.toList())
    }
}

@Composable
internal fun TripListScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("packing-checklist", Context.MODE_PRIVATE) }
    var list by remember(prefs) { mutableStateOf(TripList.decode(prefs.getString("items", "").orEmpty())) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    fun save(next: TripList) {
        prefs.edit().putString("items", next.encode()).apply()
        list = next
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("${list.items.count { it.packed }} of ${list.items.size} packed", Modifier.weight(1f), color = Quiet)
        TextButton(onClick = { clearing = true }, enabled = list.items.isNotEmpty()) { Text("Clear list") }
    }
    Button(onClick = { editing = -1 }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Add item") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (list.items.isEmpty()) item { Text("Add what you need for your trip. This list stays on this device.", Modifier.padding(vertical = 16.dp), color = Quiet) }
        itemsIndexed(list.items) { index, item ->
            Surface(color = Panel, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).toggleable(item.packed, role = Role.Checkbox, onValueChange = { save(list.toggle(index)) })
                        .heightIn(min = 56.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(item.packed, onCheckedChange = null)
                        Text(item.name, Modifier.padding(start = 12.dp))
                    }
                    TextButton(onClick = { editing = index }) { Text("Edit") }
                }
            }
        }
    }

    editing?.let { index ->
        val item = list.items.getOrNull(index)
        var name by rememberSaveable(index) { mutableStateOf(item?.name.orEmpty()) }
        AlertDialog(onDismissRequest = { editing = null },
            title = { Text(if (item == null) "Add item" else "Edit item") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Item") },
                        isError = name.isNotEmpty() && !validName(name), supportingText = { Text("One line, up to 120 characters") })
                    if (item != null) TextButton(onClick = { save(list.remove(index)); editing = null }) { Text("Remove item") }
                }
            },
            confirmButton = {
                Button(enabled = validName(name), onClick = {
                    save(if (item == null) list.add(name) else list.rename(index, name))
                    editing = null
                }) { Text(if (item == null) "Add" else "Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
    }
    if (clearing) {
        AlertDialog(onDismissRequest = { clearing = false },
            title = { Text("Clear packing checklist?") },
            text = { Text("All packed and unpacked items will be removed. This cannot be undone.") },
            confirmButton = {
                Button(onClick = { save(list.clear(confirmed = true)); clearing = false }) { Text("Clear list") }
            },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } })
    }
}
