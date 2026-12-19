package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupSheet(vm: ChatModel, close: () -> Unit, terms: () -> Unit) {
    val capacity = vm.capacity
    val saved = vm.savedHashes
    // Keep rows stable while storage and available memory refresh in the background.
    val pick = remember { capacity.recommended(saved) }
    val options = setupOptions(pick, saved)
    var selection by remember { mutableStateOf(listOfNotNull(pick).filter { it in options }) }
    val plan = capacity.plan(selection, saved)
    val all = capacity.bundle(saved)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 16.dp)) {
            Text("Offline setup", fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
            LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                item {
                    Text("Select chat models to download from Hugging Face. Use Wi-Fi and keep the app open: the screen stays on, and leaving the app or locking the phone pauses the downloads. Dictation, photo questions and image generation are optional.",
                        Modifier.padding(top = 8.dp), color = Quiet, fontSize = 14.sp)
                    if (options.isEmpty()) Text("All suggested models are saved.", Modifier.padding(vertical = 16.dp))
                    else Row {
                        TextButton(enabled = all.isNotEmpty(), onClick = { selection = all + selection.filter { it !in catalog } }) { Text("Select all that fit") }
                        TextButton(onClick = { selection = emptyList() }) { Text("Clear") }
                    }
                }
                item { PendingDownloads(vm, close) }
                items(options, key = { it.sha }) { model ->
                    val fit = if (model == visionModel) capacity.visionFit(saved) else vm.fit(model)
                    val size = if (model == visionModel) capacity.visionLabel(saved) else capacity.downloadLabel(model)
                    val selected = model in selection
                    HorizontalDivider(color = Rule)
                    Row(Modifier.fillMaxWidth().toggleable(selected, enabled = fit.allowed || selected, role = Role.Checkbox,
                        onValueChange = { selection = if (it) selection + model else selection - model }).padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (model == pick && fit.status == "Likely fits") Text("Recommended", fontSize = 12.sp, color = Violet)
                            RepoLink(model.repo, model.name)
                            Text(model.profile(), color = Violet, fontSize = 13.sp)
                            Text(model.advice(), color = Quiet, fontSize = 13.sp)
                            Text("$size  ·  ${fit.status}", fontSize = 14.sp, color = if (fit.allowed) Violet else Quiet)
                        }
                        Checkbox(selected, null, enabled = fit.allowed || selected)
                    }
                }
            }
            HorizontalDivider(color = Rule)
            if (pictureModel in selection) {
                TextButton(onClick = terms) { Text("Read both licenses · RAIL restrictions apply") }
            }
            val hint = when {
                plan.files.isEmpty() -> "Choose files above"
                plan.bytes + STORAGE_RESERVE >= capacity.disk -> "Not enough storage. Select fewer files."
                !plan.ready -> "Check memory warnings above."
                else -> "${plan.files.size} files  ·  ${(plan.bytes + 999999) / 1000000} MB remaining"
            }
            Text(hint, Modifier.padding(vertical = 10.dp), fontSize = 14.sp)
            val resume = plan.files.any { capacity.savedBytes(it) > 0 }
            if (resume) Text("Saved progress will be used if supported. Otherwise files restart from zero.", color = Quiet, fontSize = 13.sp)
            Button({ vm.downloadBatch(plan.files); close() }, Modifier.fillMaxWidth(), enabled = plan.ready) {
                Text(if (resume) "Continue selected" else "Download selected")
            }
        }
    }
}
