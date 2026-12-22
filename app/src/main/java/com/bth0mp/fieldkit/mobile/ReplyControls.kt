package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

// Unsaved settings and project text. ChatModel holds it, so a rotation keeps what was typed.
internal class ReplyEdit(val model: LocalModel?, private val options: ReplyOptions, private val saved: ModelPreset?) {
    var draft by mutableStateOf(options)
    var preset by mutableStateOf(saved)
    var project by mutableStateOf<String?>(null)
    var instruction by mutableStateOf("")
    val changed get() = draft != options || preset != saved
    // A swipe closes the sheet without losing the text. What was saved elsewhere since then wins over it.
    fun resumes(model: LocalModel?, options: ReplyOptions, preset: ModelPreset?) =
        changed && this.model == model && this.options == options && saved == preset
}

// The whole row is the switch, so the text can be tapped and TalkBack reads it with the state.
@Composable
internal fun CheckRow(label: String, checked: Boolean, enabled: Boolean = true, weight: FontWeight? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(end = 12.dp), enabled = enabled)
        Text(label, fontWeight = weight)
    }
}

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
private fun ProjectSettings(vm: ChatModel, edit: ReplyEdit) {
    val saved = vm.rules.entries
    val names = vm.rules.choices(vm.history.projects()).sortedBy { it != vm.thread.project }
    if (names.isEmpty()) return
    var editing by edit::project
    Text("Project instructions", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
    Text("Saved separately. An instruction replaces the default for chats with that exact project name, even if the name is reused.",
        color = Quiet, fontSize = 14.sp)
    names.forEach { name ->
        TextButton({ editing = name; edit.instruction = saved[name].orEmpty() }, enabled = !vm.busy && !vm.organizing) {
            Text(if (name in saved) "Edit · $name" else "Add · $name")
        }
    }
    editing?.let { name ->
        var text by edit::instruction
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
internal fun ReplyControls(vm: ChatModel, edit: ReplyEdit, hide: () -> Unit, close: () -> Unit) {
    val model = edit.model
    var preset by edit::preset
    var draft by edit::draft
    ModalBottomSheet(hide, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 22.dp)) {
            Text("Reply settings", style = MaterialTheme.typography.headlineSmall)
            if (model != vm.active) Text("The selected model changed. Close and reopen settings.", color = Violet)
            else if (model != null) {
                Text(model.name, color = Violet, fontWeight = FontWeight.SemiBold)
                Text(if (preset == null) "Using phone defaults." else "This file has its own settings. Reset preset to follow phone defaults.",
                    color = Quiet, fontSize = 14.sp)
                TextButton({ preset = if (preset == null) draft.preset() else null }) {
                    Text(if (preset == null) "Customize this model" else "Reset preset")
                }
                preset?.let { current ->
                    Choices("Model memory", Recall.entries, current.memory) { preset = current.copy(memory = it) }
                    Choices("Model style", Style.entries, current.style) { preset = current.copy(style = it) }
                    Choices("Model reply limit", Length.entries, current.length) { preset = current.copy(length = it) }
                    TextButton({ preset = ModelPreset.quick }) { Text("Quick · Brief memory, Default style, Short replies") }
                }
                if (vm.draft.length <= 1500 && draft.instructions.length <= 500) {
                    val plan = model.plan(draft, preset, vm.rules, vm.thread, vm.saver, vm.draft, vm.source)
                    Text("With this draft · ${plan.settings.style} · ${plan.outputLabel}", fontWeight = FontWeight.SemiBold)
                    Text(plan.budget(model.isGgufChat()).label, color = Quiet, fontSize = 14.sp)
                    Text(plan.memoryLabel, color = Violet)
                    Text("The question, attachment and instructions come first. Only whole exchanges that fit are added. " +
                        if (model.isGgufChat()) "The engine checks the 4,096-token total when you send." else "The engine checks its own context limit.",
                        color = Quiet, fontSize = 14.sp)
                } else Text("Shorten the draft or instructions to preview memory.", color = Quiet)
            }
            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            Text("Phone defaults", style = MaterialTheme.typography.titleMedium)
            Text("Presets override memory, style and reply limit. Memory Off here blocks recall for every model. Reset defaults keeps presets and project instructions.", color = Quiet, fontSize = 14.sp)
            Choices("Battery mode", BatteryMode.entries, draft.battery) { draft = draft.copy(battery = it) }
            Text(if (draft.battery.active(vm.saver))
                "Active when saved: still fire, up to 2 exchanges (none if memory is off) and 128 reply tokens. Your usual settings stay saved."
            else "Off ignores Android Saver. Auto follows it. On always limits chat and writing help. Writing: 128 tokens when active, otherwise 384.",
                color = Quiet, fontSize = 14.sp)
            Choices("Conversation memory", Recall.entries, draft.memory) { draft = draft.copy(memory = it) }
            Text(when (draft.memory) {
                Recall.Off -> "Use only the new question, instructions and any passage you attach. History stays saved."
                else -> "Include up to ${draft.memory.turns} recent exchanges from this chat. Long messages leave less room. Brief is lighter on older phones."
            }, color = Quiet, fontSize = 14.sp)
            Choices("Response style", Style.entries, draft.style) { draft = draft.copy(style = it) }
            Text("Default picks the most likely next word on GGUF models, so the same question gets the same answer. On LiteRT it is the model’s own setting. Focused and Creative set how much chance is allowed.", color = Quiet, fontSize = 14.sp)
            Choices("Reply limit", Length.entries, draft.length) { draft = draft.copy(length = it) }
            Text("Short: 128 tokens. Medium: 384. Default: 384 on GGUF, model-defined on LiteRT. A limit can cut off an answer.", color = Quiet, fontSize = 14.sp)
            Choices("Reduce repetition · GGUF chat only", Repetition.entries, draft.repetition) { draft = draft.copy(repetition = it) }
            Text("Mild and Strong discourage repeats in the last 64 generated tokens, Strong more firmly. Both stop a reply that keeps repeating a word, line or sentence, and keep one copy. Choose Off for intended repetition, such as a song or a drill.", color = Quiet, fontSize = 14.sp)
            CheckRow("Keep the model loaded · GGUF chat only", draft.keepLoaded, weight = FontWeight.SemiBold) {
                draft = draft.copy(keepLoaded = it)
            }
            Text("A follow-up in the same chat starts sooner, because only its new part is read. The model stays in memory for up to two minutes after a reply, only when the phone has room, and is released when you leave the app. Never for a temporary chat. A follow-up can be worded differently than with this off.", color = Quiet, fontSize = 14.sp)
            CheckRow("Review each reply before sending", draft.reviewEach, weight = FontWeight.SemiBold) {
                draft = draft.copy(reviewEach = it)
            }
            Text("On: Send opens Next reply whenever there is something to choose, such as an instruction, an attached passage, earlier exchanges or project facts. With nothing to choose it sends at once. Off: Send sends at once, with your instruction, the attached passages and the earlier exchanges that memory allows, and without project facts. Next reply still opens when an attachment cannot be sent.", color = Quiet, fontSize = 14.sp)
            TextButton({ close(); vm.previewReply() }, enabled = model == vm.active && !vm.busy && vm.draft.isNotBlank() && vm.draft.length <= 1500) {
                Text("Preview next reply · saved settings")
            }
            OutlinedTextField(draft.instructions, { draft = draft.copy(instructions = it) },
                Modifier.fillMaxWidth().padding(top = 14.dp), minLines = 2, maxLines = 5,
                shape = TopoShape, label = { Text("Default instructions") },
                placeholder = { Text("Use short steps and metric units.") },
                isError = draft.instructions.length > 500,
                supportingText = { Text("${draft.instructions.length} / 500 · Stored locally") })
            TextButton({ draft = ReplyOptions() }) { Text("Reset defaults") }
            if (edit.changed) Text("Changes not saved yet", color = Violet)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text("Cancel") }
                Button({ if (vm.configure(draft, model, preset)) close() },
                    enabled = model == vm.active && !vm.busy && draft.instructions.length <= 500) { Text("Save settings") }
            }
            ProjectSettings(vm, edit)
        }
    }
}
