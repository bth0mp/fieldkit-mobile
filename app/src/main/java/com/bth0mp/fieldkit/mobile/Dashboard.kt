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
import androidx.compose.ui.semantics.*

internal enum class Page(val title: String) {
    Home("Home"), Images("Images"), Chats("Chats"), Models("Models"), Library("Library"), Tools("Tools"), Notes("Notes"),
    Codes("Radio alphabet"), Units("Unit converter"), Signal("SOS signal"), Sensors("Compass & sensors"),
    Distance("Distance & bearing")
}

internal val mainTabs = listOf(Page.Home, Page.Chats, Page.Models, Page.Library, Page.Tools)

internal fun Page.backTo(origin: Page): Page = when (this) {
    Page.Notes -> if (origin == Page.Home) Page.Home else Page.Library
    Page.Images -> if (origin == Page.Home || origin == Page.Models) origin else Page.Chats
    Page.Codes, Page.Units, Page.Signal, Page.Sensors, Page.Distance -> Page.Tools
    else -> Page.Home
}

@Composable
fun ColumnScope.Dashboard(model: NotebookModel, notes: List<Note>, chat: ChatModel, books: LibraryModel) {
    LaunchedEffect(chat.models) {
        chat.models?.let { chat.showTab(it); books.page = Page.Models; chat.models = null }
    }
    val page = books.page
    fun go(target: Page) {
        if (target != Page.Library) books.attaching = false
        if (target != page) books.shortcutFrom = page
        books.page = target
    }
    fun up() = go(page.backTo(books.shortcutFrom))
    BackHandler(page != Page.Home) { up() }
    when (page) {
        Page.Home -> HomeScreen(chat, books, model, notes.size, ::go)
        Page.Chats -> Chats(chat, books, notes, { go(Page.Images) }) { go(Page.Library) }
        Page.Images -> Images(chat, ::up, { chat.showTab(ModelTab.Image); go(Page.Models) })
        Page.Models -> ModelBrowser(chat, { go(Page.Images) }) { go(Page.Chats) }
        Page.Library -> LibraryScreen(books, notes, chat)
        Page.Notes -> Notes(model, notes) { go(Page.Library) }
        Page.Tools -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Heading("Tools") }
            item { ToolLink(Page.Sensors.title, "Magnetic heading, level and air pressure") { go(Page.Sensors) } }
            item { ToolLink(Page.Distance.title, "Measure between two coordinates offline") { go(Page.Distance) } }
            item { ToolLink("Unit converter", "Distance, weight and temperature") { go(Page.Units) } }
            item { ToolLink("Radio alphabet", "Spell a word over the radio") { go(Page.Codes) } }
            item { ToolLink("SOS signal", "Morse timing for light or sound") { go(Page.Signal) } }
        }
        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Mark.Back, "Back") { go(Page.Tools) }
                Text(page.title, style = MaterialTheme.typography.titleLarge)
            }
            when (page) {
                Page.Sensors -> SensorPanel()
                Page.Distance -> DistancePanel()
                Page.Units -> Converter()
                Page.Codes -> Radio()
                else -> {
                    Text("···  ———  ···", Modifier.padding(vertical = 30.dp), fontSize = 32.sp, color = Violet)
                    Text("Three short signals, three long, then three short. A long signal lasts three times as long as a short one. Keep a one-unit gap between signals.")
                    Text("Reference only. This screen does not call for help or send a signal.", Modifier.padding(vertical = 16.dp), color = Quiet)
                }
            }
            return
        }
    }
    HorizontalDivider(color = Rule)
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        for (tab in mainTabs) {
            val active = page == tab || (page == Page.Images && tab == Page.Chats) || (page == Page.Notes && tab == Page.Library)
            val color = if (active) Violet else Quiet
            Surface(onClick = { go(tab) }, modifier = Modifier.weight(1f).semantics { selected = active }, color = Ink) {
                Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(Mark.valueOf(tab.name), color, 24)
                    Text(tab.title, color = color, maxLines = 1, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
fun ToolLink(title: String, hint: String, open: () -> Unit) {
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
