package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T : Enum<T>> Choices(label: String, entries: List<T>, active: T, change: (T) -> Unit) {
    Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        entries.forEach { entry ->
            FilterChip(entry == active, { change(entry) }, { Text(entry.name) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Soft, selectedLabelColor = Violet))
        }
    }
}

@Composable
private fun ProjectSettings(vm: ChatModel) {
    val saved = vm.rules.entries
    val names = vm.rules.choices(vm.history.projects()).sortedBy { it != vm.thread.project }
    if (names.isEmpty()) return
    var editing by remember { mutableStateOf<String?>(null) }
    Text("Project instructions", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
    Text("Saved separately. An instruction replaces the default for chats with that exact project name, even if the name is reused.",
        color = Quiet, fontSize = 14.sp)
    names.forEach { name ->
        TextButton({ editing = name }, enabled = !vm.busy && !vm.organizing) {
            Text(if (name in saved) "Edit · $name" else "Add · $name")
        }
    }
    editing?.let { name ->
        var text by remember(name) { mutableStateOf(saved[name].orEmpty()) }
        val enabled = !vm.busy && !vm.organizing && name in names
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(name) },
            text = {
                OutlinedTextField(text, { if (it.length <= PROJECT_LIMIT) text = it },
                    label = { Text("Project instruction") }, minLines = 2, maxLines = 5,
                    supportingText = { Text("${text.length} / $PROJECT_LIMIT · Local to this phone") })
            },
            confirmButton = {
                Button({ vm.setInstruction(name, text); editing = null }, enabled = enabled && text.isNotBlank()) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (name in saved) TextButton({ vm.setInstruction(name, ""); editing = null }, enabled = enabled) { Text("Remove") }
                    TextButton({ editing = null }) { Text("Cancel") }
                }
            })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReplyControls(vm: ChatModel, close: () -> Unit) {
    var draft by remember { mutableStateOf(vm.options) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 22.dp)) {
            Text("Reply settings", style = MaterialTheme.typography.headlineSmall)
            Text("Applies to future replies on this phone. Reset changes only the defaults below.", color = Quiet, fontSize = 14.sp)
            Choices("Battery mode", BatteryMode.entries, draft.battery) { draft = draft.copy(battery = it) }
            Text(if (draft.battery.active(vm.saver))
                "Active when saved: still fire, up to 2 exchanges (none if memory is off) and 128 reply tokens. Your usual settings stay saved."
            else "Auto follows Android Battery Saver. On pauses the fire and limits chat memory and reply length.",
                color = Quiet, fontSize = 14.sp)
            Choices("Conversation memory", Recall.entries, draft.memory) { draft = draft.copy(memory = it) }
            Text(when (draft.memory) {
                Recall.Off -> "Use only the new question, instructions and any passage you attach. History stays saved."
                else -> "Include up to ${draft.memory.turns} recent exchanges from this chat. Long messages leave less room. Brief is lighter on older phones."
            }, color = Quiet, fontSize = 14.sp)
            Choices("Response style", Style.entries, draft.style) { draft = draft.copy(style = it) }
            Choices("Reply limit", Length.entries, draft.length) { draft = draft.copy(length = it) }
            Text("Short: 128 tokens. Medium: 384. Default follows the model. A limit can cut off an answer.", color = Quiet, fontSize = 14.sp)
            OutlinedTextField(draft.instructions, { draft = draft.copy(instructions = it) },
                Modifier.fillMaxWidth().padding(top = 14.dp), minLines = 2, maxLines = 5,
                shape = RoundedCornerShape(16.dp), label = { Text("Default instructions") },
                placeholder = { Text("Use short steps and metric units.") },
                isError = draft.instructions.length > 500,
                supportingText = { Text("${draft.instructions.length} / 500 · Stored locally") })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ draft = ReplyOptions() }) { Text("Reset") }
                Button({ vm.configure(draft); close() }, enabled = !vm.busy && draft.instructions.length <= 500) { Text("Save settings") }
            }
            ProjectSettings(vm)
        }
    }
}
