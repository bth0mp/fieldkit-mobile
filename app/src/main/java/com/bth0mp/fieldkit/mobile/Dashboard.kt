package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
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
internal fun ColumnScope.Dashboard(model: NotebookModel, notes: List<Note>?, chat: ChatModel, books: LibraryModel, maps: MapsModel) {
    var mapSource by rememberSaveable { mutableStateOf<String?>(null) }
    if (!chat.temporary && !chat.reviewing) mapSource?.let { source ->
        MapsPanel(maps, notes, source) { mapSource = null }
        return
    }
    val page = if (chat.temporary || chat.reviewing) Page.Chats else books.page
    var leaving by remember(chat.temporary) { mutableStateOf<Page?>(null) }
    fun go(target: Page) {
        if (chat.reviewing && target != Page.Chats) return
        if (chat.temporary && target != Page.Chats) {
            if (chat.busy) chat.error = "Stop the reply before leaving temporary chat."
            else leaving = target
            return
        }
        if (target != Page.Library) books.attaching = false
        if (target != page) books.shortcutFrom = page
        books.page = target
    }
    LaunchedEffect(chat.models) {
        chat.models?.let { chat.showTab(it); go(Page.Models); chat.models = null }
    }
    leaving?.let { target -> EndTemporary(chat, { leaving = null }) { go(target) } }
    fun up() = go(page.backTo(books.shortcutFrom))
    BackHandler(page != Page.Home) { up() }
    // Chats no longer waits for a transfer, so its progress is shown on every page but Models, imports included.
    if (page != Page.Models) chat.downloading?.let { file ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${chat.progressLabel}${file.name} · ${transferStatus(chat.percent, chat.pausing)}", Modifier.weight(1f), maxLines = 2)
            TextButton(chat::cancelDownload, enabled = !chat.pausing) { Text(if (chat.importing) "Cancel" else "Pause") }
        }
    }
    if (page != Page.Library) books.indexing?.let { count ->
        TextButton(books::pauseIndex) { Text("Indexing · ${count.summary} · Pause") }
    }
    when (page) {
        Page.Home -> HomeScreen(chat, books, model, notes?.size, ::go)
        Page.Chats -> BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val compact = maxHeight < 380.dp
            // With a landscape IME the remaining space can be shorter than the
            // controls themselves. Keep the composer end in view and allow panning.
            val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
            val minimum = when {
                chat.busy -> 152.dp
                large -> 440.dp
                else -> 360.dp
            }
            val pan = rememberScrollState()
            val layout = if (maxHeight < minimum) Modifier.fillMaxWidth()
                .verticalScroll(pan, reverseScrolling = true).height(minimum) else Modifier.fillMaxSize()
            Column(layout) {
                if (chat.temporary) {
                    // No saved-state checkpoint for temporary text, including the IME field.
                    CompositionLocalProvider(androidx.compose.runtime.saveable.LocalSaveableStateRegistry provides null) {
                        Chats(chat, books, notes, { go(Page.Images) }, compact) { go(Page.Library) }
                    }
                } else Chats(chat, books, notes, { go(Page.Images) }, compact) { go(Page.Library) }
            }
        }
        Page.Images -> Images(chat, ::up, { chat.showTab(ModelTab.Image); go(Page.Models) })
        Page.Models -> ModelBrowser(chat, { go(Page.Images) }) { go(Page.Chats) }
        Page.Library -> LibraryScreen(books, notes, chat)
        Page.Notes -> Notes(model, notes.orEmpty(), { mapSource = "Notes" }) { go(Page.Library) }
        Page.Tools -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Heading("Tools") }
            item { ToolLink("Maps and waypoints", "Offline area, saved places and field journal") { mapSource = "Tools" } }
            item { ToolLink(Page.Sensors.title, "Magnetic heading, level and air pressure") { go(Page.Sensors) } }
            item { ToolLink(Page.Distance.title, "Measure between two coordinates offline") { go(Page.Distance) } }
            item { ToolLink(Page.Units.title, "Length, mass, volume, pressure and temperature") { go(Page.Units) } }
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
    val iconsOnly = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f ||
        WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0 ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 355
    Row(Modifier.fillMaxWidth().background(Ink).semantics { isTraversalGroup = true }) {
        for (tab in mainTabs) {
            val active = page == tab || (page == Page.Images && tab == Page.Chats) || (page == Page.Notes && tab == Page.Library)
            val color = if (active) Violet else Color(0xffdcdce4)
            Surface(onClick = { go(tab) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                selected = active
                role = Role.Tab
                if (iconsOnly) contentDescription = tab.title
            }, color = Ink) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.fillMaxWidth().height(2.dp).background(if (active) Violet else Ink))
                    Spacer(Modifier.height(9.dp))
                    Glyph(Mark.valueOf(tab.name), color, 26)
                    if (!iconsOnly) Text(tab.title.uppercase(), Modifier.padding(top = 3.dp), color = color,
                        maxLines = 1, style = TopoLabel, fontSize = 11.sp)
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
fun ToolLink(title: String, hint: String, open: () -> Unit) {
    Surface(onClick = open, color = Panel, shape = TopoShape, border = BorderStroke(1.dp, Rule)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(hint, color = Quiet)
            }
            Glyph(Mark.Next, Quiet, 16)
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
            Text(spell(input) ?: "Use A–Z, digits and spaces only, up to 60 characters.", color = Violet,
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
