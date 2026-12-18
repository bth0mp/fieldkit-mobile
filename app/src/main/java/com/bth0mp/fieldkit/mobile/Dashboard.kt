package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class Page(val title: String) {
    Home("Basecamp"), Kit("Field kit"), Codes("Quick reference"), Units("Unit converter")
}

@Composable
fun Masthead() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Fieldkit AI", fontSize = 33.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp)
            Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEE d MMM")), color = Quiet)
        }
        Campfire()
    }
}

@Composable
fun ColumnScope.Dashboard(model: NotebookModel, notes: List<Note>) {
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    BackHandler(page != Page.Home) { page = if (page == Page.Kit) Page.Home else Page.Kit }
    if (page == Page.Home) Library(model, notes)
    else if (page == Page.Kit) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(vertical = 22.dp)) {
            item { Text("Field kit", fontSize = 32.sp, fontWeight = FontWeight.Bold) }
            item { Text("Navigation and guides", color = Quiet) }
            item { ToolLink(Page.Codes.title, "Spell a word over the radio") { page = Page.Codes } }
            item { Text("Planning", color = Quiet) }
            item { ToolLink(Page.Units.title, "Distance, weight and temperature") { page = Page.Units } }
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { page = Page.Kit }) { Text("Back") }
            Text(page.title, style = MaterialTheme.typography.titleLarge)
        }
        if (page == Page.Units) Converter() else Radio()
        return
    }
    HorizontalDivider(color = Panel)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (tab in listOf(Page.Home, Page.Kit)) {
            Surface(onClick = { page = tab }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(16.dp),
                color = if (page == tab) Panel else Ink) {
                Box(Modifier.heightIn(min = 50.dp), contentAlignment = Alignment.Center) {
                    Text(tab.title, color = if (page == tab) Violet else Quiet, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ToolLink(title: String, hint: String, open: () -> Unit) {
    Surface(onClick = open, color = Panel, shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(hint, color = Quiet)
            }
            Text("›", fontSize = 28.sp, color = Violet)
        }
    }
}

@Composable
private fun Converter() {
    var pair by remember { mutableStateOf(Pairing.Miles) }
    var reverse by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    val from = if (reverse) pair.to else pair.from
    val to = if (reverse) pair.from else pair.to
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                for (unit in Pairing.entries) {
                    FilterChip(selected = pair == unit, onClick = { pair = unit; reverse = false },
                        label = { Text("${unit.from} / ${unit.to}") })
                }
            }
        }
        item { OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Value in $from") }) }
        item { TextButton(onClick = { reverse = !reverse }) { Text("Swap units  ⇄") } }
        item {
            val answer = pair.convert(input, reverse)
            if (answer != null) Text("$answer $to", fontSize = 32.sp, color = Violet)
            else Text(if (input.isEmpty()) "Enter a value to convert." else "Use up to 18 characters with a decimal point, no commas.", color = Quiet)
            Text("Rounded to six decimal places", color = Quiet, fontSize = 12.sp)
        }
    }
}

@Composable
private fun Radio() {
    var input by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Radio alphabet", style = MaterialTheme.typography.headlineSmall) }
        item { OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Word or phrase") }) }
        if (input.isNotBlank()) item {
            Text(spell(input) ?: "Use A–Z and spaces only, up to 60 characters.", color = Violet,
                style = MaterialTheme.typography.titleLarge)
        }
        itemsIndexed(alphabet) { index, word ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(('A' + index).toString(), Modifier.width(44.dp), color = Violet)
                Text(word)
            }
            HorizontalDivider(color = Panel)
        }
    }
}
