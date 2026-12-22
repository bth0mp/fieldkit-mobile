package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
internal fun ColumnScope.HomeScreen(chat: ChatModel, books: LibraryModel, notebook: NotebookModel, notes: Int?, go: (Page) -> Unit) {
    fun library(search: Boolean = false) {
        if (!books.busy) {
            books.showIndex(search)
        }
        go(Page.Library)
    }
    fun models() {
        chat.showTab(ModelTab.Text)
        go(Page.Models)
    }
    val active = chat.active
    val transfer = chat.downloading
    var drafts by remember { mutableStateOf(false) }
    if (drafts) DraftDialog(books.recovery, books.home) { drafts = false }
    var preflight by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    if (preflight) {
        PreflightSheet(chat, books, close = { preflight = false }) { target ->
            preflight = false
            when (target) {
                Page.Models -> models()
                Page.Library -> library()
                else -> go(target)
            }
        }
    }
    var settings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var appearance by remember { mutableStateOf(false) }
    val recovery = books.recovery
    val warning = when {
        recovery.failed -> "Draft recovery · check storage"
        recovery.pending.isNotEmpty() -> "Review saved drafts · ${recovery.pending.size}"
        recovery.enabled && recovery.invalid.isNotEmpty() -> "Draft recovery · some text not saved"
        else -> null
    }
    val status = when {
        recovery.saving -> "updating…"
        recovery.failed -> "check storage"
        recovery.enabled -> "on"
        else -> "off"
    }
    if (appearance) AppearanceSettings(chat) { appearance = false }
    if (settings && !drafts && !appearance) {
        AlertDialog(onDismissRequest = { settings = false }, title = { Text("Settings") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                VaultSettingsLink()
                ToolLink("Appearance and battery", "Text, fire animation and battery mode") { appearance = true }
                ToolLink("Draft recovery", warning ?: "Save drafts on this phone · $status") { drafts = true }
            }
        }, confirmButton = { TextButton({ settings = false }) { Text("Done") } })
    }
    val bannerList = rememberLazyListState()
    val bannerOnScreen by remember { derivedStateOf { bannerList.firstVisibleItemIndex == 0 } }
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val layout = homeLayout(maxWidth.value, LocalDensity.current.fontScale)
        LazyColumn(Modifier.fillMaxSize(), state = bannerList, contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                FireBanner(chat.lightMode || !bannerOnScreen, chat.appearance.reduced, active?.name,
                    layout.stackLabels) { library(true) }
            }
            item { AskPanel(chat, books, notebook, go, layout.modesPerRow) }
            if (warning != null) item {
                TextButton({ drafts = true }, Modifier.fillMaxWidth()) { Text(warning) }
            }
            if (transfer != null) item {
                TextButton(onClick = ::models) { Text("Downloading ${transfer.name}  ·  ${transferStatus(chat.percent, chat.pausing)}") }
            }
            item {
                TileRow(layout, {
                    HomeTile("Chat model", active?.name ?: "Choose model", active == null, ::models)
                }, {
                    HomeTile("Image model", if (chat.pictureReady) "SD 1.5 · LCM" else "Get model", !chat.pictureReady) {
                        if (chat.pictureReady) go(Page.Images) else { chat.showTab(ModelTab.Image); go(Page.Models) }
                    }
                })
            }
            item {
                TileRow(layout, {
                    HomeTile("Chat history", if (chat.busy) "Reply in progress"
                        else count(chatCount(chat.history.size, chat.olderChats.size), "chat")) {
                        go(Page.Chats); if (!chat.busy) chat.recent = true
                    }
                }, {
                    HomeTile("Offline library", count(books.files.size + books.linked.size + books.pdfText.states.size, "file")) { library() }
                })
            }
            item {
                TileRow(layout, {
                    HomeTile("Notes", notesCountLabel(notes)) { go(Page.Notes) }
                }, {
                    HomeTile("Images", when {
                        chat.rendering -> "Creating…"
                        chat.bitmap != null -> "Latest image"
                        else -> "Create image"
                    }) { go(Page.Images) }
                })
            }
            item { HomeLink("Offline readiness", "Check your model, library and storage") { preflight = true } }
            item { HomeLink("Settings", "Privacy · Appearance · Draft recovery $status") { settings = true } }
        }
    }
}

private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

@Composable
private fun TileRow(layout: HomeLayout, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
    if (layout.tilesPerRow == 1) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) { first(); second() }
    } else {
        Row(modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { first() }
            Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { second() }
        }
    }
}

@Composable
private fun HomeTile(label: String, detail: String, accent: Boolean = false, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp), shape = TopoShape,
        color = Panel, border = BorderStroke(1.dp, Rule)) {
        Column(Modifier.padding(12.dp)) {
            Text(label.uppercase(), style = TopoLabel, fontSize = 11.sp, letterSpacing = .8.sp, color = Quiet)
            Text(detail, Modifier.padding(top = 8.dp), fontWeight = FontWeight.Medium, fontSize = 14.5.sp,
                lineHeight = 19.sp, color = if (accent) Violet else Color.White)
        }
    }
}

@Composable
private fun HomeLink(title: String, hint: String, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), shape = TopoShape,
        color = Panel, border = BorderStroke(1.dp, Rule)) {
        Row(Modifier.heightIn(min = 62.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp)
                Text(hint, color = Quiet, fontSize = 13.sp, lineHeight = 18.sp)
            }
            Glyph(Mark.Next, Quiet, 16)
        }
    }
}
