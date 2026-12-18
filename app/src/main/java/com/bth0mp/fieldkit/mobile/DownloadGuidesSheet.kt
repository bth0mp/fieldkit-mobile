package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.clickable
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
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadGuidesSheet(vm: LibraryModel) {
    val files = vm.files
    val existing = remember(files) { fieldGuides.associateWith { g -> files.find { it.name.equals(g.filename, true) } } }
    val verified = key(files) {
        produceState<Set<FieldGuide>?>(null) {
            value = withContext(Dispatchers.IO) { existing.filter { (guide, file) -> file != null && guide.matches(file) }.keys }
        }.value
    }
    val available = fieldGuides.filter { existing[it] == null }.toSet()
    var picked by remember { mutableStateOf(emptySet<FieldGuide>()) }
    var query by remember { mutableStateOf("") }
    val results = remember(query) { browseGuides(query) }
    val selectable = available.intersect(results.toSet())
    val selected = picked.intersect(available)
    val hidden = (selected - selectable).size
    val active = vm.transfer
    val close = { if (!vm.busy) vm.showDownloads = false }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = {
        it != SheetValue.Hidden || !vm.busy
    })
    ModalBottomSheet(onDismissRequest = close, sheetState = state, containerColor = Panel,
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Download guides", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Action(Mark.Close, "Close downloads", !vm.busy, close)
            }
            val failures = vm.guideResults.values.count { it != "Saved" }
            if (active == null && verified != null) {
                val failed = if (failures > 0) " · $failures failed, see below" else ""
                Text("${verified.size} of ${fieldGuides.size} saved$failed", color = Violet,
                    modifier = Modifier.padding(bottom = 8.dp), fontSize = 14.sp)
            }
            Find(query, "Search titles, topics or publishers") { query = it.take(80) }
            LazyColumn(Modifier.weight(1f, fill = false), state = key(query) { rememberLazyListState() }) {
                item {
                    Text("Save guides to search and ask about offline. Downloads use nps.gov or weather.gov. Use Wi-Fi and keep this screen open.",
                        color = Quiet, fontSize = 14.sp)
                    Text("Text only · no live alerts · follow local advice", color = Violet,
                        modifier = Modifier.padding(vertical = 10.dp), fontSize = 13.sp)
                }
                if (results.isEmpty()) item { Text("No matching guides. Try camping or weather.", color = Quiet) }
                results.groupBy { it.publisher }.forEach { (name, group) ->
                    val pack = group.filter { it in available }.toSet()
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(group.first().topic, color = Violet, fontWeight = FontWeight.SemiBold)
                                Text(name, color = Quiet, fontSize = 13.sp)
                            }
                            if (pack.isNotEmpty() && query.isBlank()) {
                                val all = selected.containsAll(pack)
                                TextButton({ picked = if (all) selected - pack else selected + pack }, enabled = !vm.busy) {
                                    Text(if (all) "Clear pack" else "Select pack")
                                }
                            }
                        }
                    }
                    items(group, key = { it.filename }) { guide ->
                        val file = existing[guide]
                        val ready = verified?.contains(guide) == true
                        val checked = guide in selected
                        val action = when {
                            ready && file != null -> Modifier.clickable(enabled = !vm.busy, onClickLabel = "Read offline") {
                                close(); vm.open(file)
                            }
                            file != null -> Modifier
                            else -> Modifier.toggleable(checked, enabled = !vm.busy, role = Role.Checkbox) {
                                picked = if (it) selected + guide else selected - guide
                            }
                        }
                        Row(Modifier.fillMaxWidth().then(action).heightIn(min = 58.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                                Text(guide.title, fontWeight = FontWeight.Medium)
                                val status = when {
                                    ready -> "Saved · Read offline"
                                    file != null && verified == null -> "Checking copy…"
                                    file != null -> "Different file with this name · not replaced"
                                    active == guide -> "Downloading…"
                                    else -> vm.guideResults[guide]
                                }
                                Text(status ?: "${(guide.bytes + 999) / 1000} KB on phone", fontSize = 13.sp,
                                    color = if (ready) Violet else Quiet)
                            }
                            if (ready) Glyph(Mark.Next, Violet)
                            else if (file == null) Checkbox(checked, onCheckedChange = null, enabled = !vm.busy)
                        }
                        HorizontalDivider(color = Rule)
                    }
                }
            }
            if (active != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (vm.stopping) "Stopping…" else active.title, Modifier.weight(1f))
                    TextButton(vm::stopGuides, enabled = !vm.stopping) { Text("Stop") }
                }
            } else if (available.isNotEmpty()) {
                if (selected.isNotEmpty()) {
                    val extra = if (hidden == 0) "" else " · $hidden outside search"
                    Text("${(selected.sumOf { it.bytes } + 999) / 1000} KB on phone$extra", color = Quiet,
                        fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val all = selected.containsAll(selectable)
                    TextButton({ picked = if (all) selected - selectable else selected + selectable },
                        Modifier.weight(1f), enabled = selectable.isNotEmpty()) {
                        Text(if (all) "Clear" else if (query.isBlank()) "Select all" else "Select results")
                    }
                    Button({ vm.downloadGuides(selected) }, enabled = selected.isNotEmpty() && !vm.busy) {
                        Text(if (selected.isEmpty()) "Download" else "Download ${selected.size}")
                    }
                }
            } else Button(close, Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Done") }
        }
    }
}
