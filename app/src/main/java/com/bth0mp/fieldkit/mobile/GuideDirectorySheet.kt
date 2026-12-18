package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
private fun OfflineReading(close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text("Offline reading") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("On Wi-Fi, open a site and save the files you want. Check the edition and available space. Downloads aren’t added automatically.")
                Text("TXT or Markdown · Use Import guide pack for UTF-8 files up to 1 MB each, 20 files and 5 MB per batch.")
                Text("ZIM · Put archives in a dedicated folder, then use Link ZIM folder. Build an index to search article text.")
                Text("PDF · Open PDF reader in Library for private copies up to 32 MiB. Use a separate reader for larger files, EPUB or maps. Unzip archives first. Test offline before leaving.")
            }
        }, confirmButton = { TextButton(close) { Text("Got it") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideDirectorySheet(close: () -> Unit) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var tips by rememberSaveable { mutableStateOf(false) }
    val results = remember(query, topic) { guideMatches(query, topic) }
    val topics = remember { guideSites.map { it.topic }.distinct() }
    if (tips) OfflineReading { tips = false }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Panel, contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Guide resources", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                Action(Mark.Close, "Close guide resources", true, close)
            }
            Find(query, "Search sites, topics or formats") { query = it.take(80) }
            val scroll = key(query, topic) { rememberLazyListState() }
            LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            TextButton({ choosing = true }) { Text("${topic ?: "All topics"} ▾") }
                            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                                DropdownMenuItem(text = { Text("All topics") }, onClick = { topic = null; choosing = false })
                                topics.forEach { label ->
                                    DropdownMenuItem(text = { Text(label) }, onClick = { topic = label; choosing = false })
                                }
                            }
                        }
                        TextButton({ tips = true }) { Text("Offline reading") }
                    }
                    val count = if (results.size == 1) "1 site" else "${results.size} sites"
                    Text("$count · Search stays on this phone. Links open online outside Fieldkit.",
                        Modifier.padding(bottom = 12.dp), color = Quiet, fontSize = 13.sp)
                    if (results.isEmpty()) {
                        Text("No sites match. Try a subject like radio or a format like PDF.")
                        TextButton({ query = ""; topic = null }) { Text("Show all sites") }
                    }
                }
                items(results, key = { it.url }) { site ->
                    HorizontalDivider(color = Rule)
                    Column(Modifier.fillMaxWidth().clickable(onClickLabel = "Open ${site.host} in browser") {
                        context.openResource(site.url)
                    }.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(site.topic, color = Quiet, style = MaterialTheme.typography.labelMedium)
                        Text("${site.name} ↗", color = Violet, fontWeight = FontWeight.SemiBold)
                        Text(site.description, fontSize = 15.sp)
                        Text("${site.host}  ·  ${site.formats}", color = Quiet, fontSize = 13.sp)
                        Text(site.readingHint, color = Quiet, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
