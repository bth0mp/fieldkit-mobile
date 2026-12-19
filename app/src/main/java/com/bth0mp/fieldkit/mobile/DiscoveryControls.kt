package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*

@Composable
internal fun DiscoveryControls(tab: ModelTab, ranking: Ranking, filter: BrowseFilter, live: Boolean,
    sort: (Ranking) -> Unit, narrow: (BrowseFilter) -> Unit) {
    var menu by remember(tab) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            FilterChip(filter != BrowseFilter.All, { menu = true },
                label = { Text(if (filter == BrowseFilter.All) "Filter ▾" else "${filter.label} ▾") })
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                for (option in tab.filtersForTab()) {
                    if (live && option in listOf(BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Gguf, BrowseFilter.Light)) continue
                    DropdownMenuItem(text = { Text(option.label, color = if (option == filter) Violet else MaterialTheme.colorScheme.onSurface) },
                        onClick = { narrow(option); menu = false })
                }
            }
        }
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in Ranking.entries) {
                FilterChip(ranking == option, { sort(option) }, label = { Text(option.label) })
            }
        }
    }
}

@Composable
internal fun ModelAdvice(capacity: Capacity, pick: LocalModel?, close: () -> Unit) {
    val small = catalog.first()
    AlertDialog(onDismissRequest = close, title = { Text("Which model?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${ramLabel(capacity.available)} available out of ${ramLabel(capacity.total)} RAM", color = Violet)
                Text(pick?.let { "Start with ${it.name} for chat. ${it.advice()}. Allow about ${ramLabel(it.memoryBudget(), true)} of available RAM." }
                    ?: "No clear chat pick. Close unused apps, check storage and try again.")
                Text("Smallest chat file: ${small.name} (${small.label}). For more languages, try the Multilingual filter. Language quality varies.")
                Text("Low, Medium and High describe memory demand, not answer quality. RAM estimates include working space. ‘Ran here’ means the model produced output on this phone. For installed GGUF chat models, tap Test on this phone to time a short reply without using your chats.")
                Text("Smart puts the suggested chat model and likely fits first. Other sorts rank each section by repository. Downloads cover 30 days across all files. Trending uses Hugging Face’s score, then downloads.")
                Text("Typing and sorting are local. Browse online or submit a search for current Hugging Face results. Changing the sort returns to the offline catalog. Tap a name to visit its publisher.")
            }
        }, confirmButton = { TextButton(close) { Text("Got it") } })
}
