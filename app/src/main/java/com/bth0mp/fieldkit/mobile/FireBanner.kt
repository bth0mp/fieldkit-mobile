package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

@Composable
internal fun FireBanner(paused: Boolean, reduced: Boolean, model: String?, stackLabels: Boolean, search: () -> Unit) {
    val day by produceState(LocalDate.now()) {
        while (true) { value = LocalDate.now(); delay(30000) }
    }
    val date = remember(day) { day.format(DateTimeFormatter.ofPattern("EEE d MMM")).uppercase() }
    val label = TopoLabel.copy(fontSize = 11.5.sp, letterSpacing = .7.sp)
    val modelLabel = model?.let { "CHAT MODEL · ${it.substringBefore(" · ").uppercase()}" } ?: "NO CHAT MODEL YET"
    @Composable fun SearchButton() {
        Box(Modifier.border(1.dp, AskBorder, TopoShape)) { Action(Mark.Search, "Search library", act = search) }
    }
    Column(Modifier.padding(top = 4.dp)) {
        HorizontalDivider(color = Rule)
        Row(Modifier.fillMaxWidth().heightIn(min = 30.dp), verticalAlignment = Alignment.CenterVertically) {
            if (stackLabels) {
                Column(Modifier.weight(1f).padding(top = 4.dp, bottom = 4.dp, end = 6.dp)) {
                    Text(date, style = label, color = Quiet)
                    Text(modelLabel, style = label, color = Violet, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                SearchButton()
            } else {
                Text(date, style = label, color = Quiet)
                Spacer(Modifier.width(8.dp))
                Text(modelLabel, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    style = label, color = Violet, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = Rule)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth.value / LocalDensity.current.fontScale
            Row(Modifier.fillMaxWidth().heightIn(min = 96.dp), verticalAlignment = Alignment.CenterVertically) {
                TopoTitle("Fieldkit AI", Modifier.weight(1f))
                Box(Modifier.size(if (width >= 328f) 92.dp else 68.dp), contentAlignment = Alignment.Center) {
                    Campfire(paused, reduced)
                }
                if (!stackLabels) {
                    Spacer(Modifier.width(10.dp))
                    SearchButton()
                }
            }
        }
    }
}
