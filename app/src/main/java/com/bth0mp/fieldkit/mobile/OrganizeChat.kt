package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun ProjectFilter(projects: List<String>, current: String?, choose: (String?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(current == null, { choose(null) }, { Text("All chats") }) }
        items(projects) { name -> FilterChip(current == name, { choose(name) }, { Text(name) }) }
    }
}

// The chat being organized, with its unsaved name, project and pin. ChatModel holds it, so a rotation keeps them.
internal class OrganizeEdit(val log: ThreadLog) {
    var name by mutableStateOf(log.title)
    var folder by mutableStateOf(log.project)
    var pinned by mutableStateOf(log.pinned)
}

@Composable
internal fun OrganizeChat(vm: ChatModel, edit: OrganizeEdit, projects: List<String>, close: () -> Unit, saved: (String) -> Unit) {
    val log = edit.log
    var name by edit::name
    var folder by edit::folder
    var pinned by edit::pinned
    val enabled = !vm.organizing
    AlertDialog(onDismissRequest = { if (enabled) close() }, title = { Text("Organize chat") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { if (it.length <= 80) name = it }, label = { Text("Chat name") },
                placeholder = { Text("Use first question") }, enabled = enabled, singleLine = true)
            OutlinedTextField(folder, { if (it.length <= 40) folder = it }, label = { Text("Project") },
                placeholder = { Text("No project") }, enabled = enabled, singleLine = true)
            if (projects.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(projects) { item -> FilterChip(folder == item, { folder = if (folder == item) "" else item },
                    { Text(item) }, enabled = enabled) }
            }
            Text("Projects group chats on this phone. They don’t share messages with other chats.", color = Quiet)
            Row(Modifier.fillMaxWidth().toggleable(pinned, enabled, Role.Checkbox) { pinned = it }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(pinned, null, enabled = enabled)
                Text("Pin to top", Modifier.padding(start = 12.dp))
            }
            HorizontalDivider(color = Rule)
            TranscriptAction(log, enabled)
        }
    }, confirmButton = {
        Button({ vm.organize(log, name, pinned, folder) { saved(folder.trim()) } }, enabled = enabled) {
            Text(if (enabled) "Save" else "Saving…")
        }
    }, dismissButton = { TextButton(close, enabled = enabled) { Text("Cancel") } })
}