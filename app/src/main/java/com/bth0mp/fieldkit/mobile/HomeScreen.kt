package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    if (settings) AppearanceSettings(chat) { settings = false }
    val bannerList = rememberLazyListState()
    val bannerOnScreen by remember { derivedStateOf { bannerList.firstVisibleItemIndex == 0 } }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = bannerList, contentPadding = PaddingValues(bottom = 16.dp)) {
        item { FireBanner(chat.lightMode || !bannerOnScreen, chat.appearance.reduced) { library(true) } }
        item { AskPanel(chat, books, notebook, go) }
        item { VaultSettingsLink() }
        item {
            TextButton({ settings = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Glyph(Mark.Tune, Violet, 18)
                Spacer(Modifier.width(8.dp))
                Text("Settings · Appearance and battery")
            }
        }
        item {
            val recovery = books.recovery
            TextButton({ drafts = true }, Modifier.fillMaxWidth()) {
                Text(when {
                    recovery.failed -> "Draft recovery · check storage"
                    recovery.pending.isNotEmpty() -> "Review saved drafts · ${recovery.pending.size}"
                    recovery.enabled && recovery.invalid.isNotEmpty() -> "Draft recovery · some text not saved"
                    recovery.saving -> "Draft recovery · updating…"
                    recovery.enabled -> "Draft recovery · on"
                    else -> "Draft recovery · off"
                })
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Models", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                TextButton(onClick = ::models) { Text("Browse models") }
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModelTile(Mark.Chats, "Chat", active?.name ?: "Choose model", ::models)
                ModelTile(Mark.Photo, "Image", if (chat.pictureReady) "SD 1.5 · LCM" else "Get model") {
                    if (chat.pictureReady) go(Page.Images) else { chat.showTab(ModelTab.Image); go(Page.Models) }
                }
            }
            if (transfer != null) TextButton(onClick = ::models) { Text("Downloading ${transfer.name}  ·  ${transferStatus(chat.percent, chat.pausing)}") }
        }
        item {
            Text("On this phone", Modifier.padding(top = 18.dp, bottom = 13.dp), fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
            Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Panel)) {
                Shortcut(Mark.History, "Chat history", if (chat.busy) "Reply in progress"
                    else count(chatCount(chat.history.size, chat.olderChats.size), "chat")) {
                    go(Page.Chats); if (!chat.busy) chat.recent = true
                }
                Shortcut(Mark.Book, "Offline library", count(books.files.size + books.linked.size, "file")) { library() }
                Shortcut(Mark.Compose, "Notes", notesCountLabel(notes)) { go(Page.Notes) }
                Shortcut(Mark.Photo, "Images", when {
                    chat.rendering -> "Creating…"
                    chat.bitmap != null -> "Latest image"
                    else -> "Create image"
                }, last = true) { go(Page.Images) }
            }
        }
        item {
            Surface(onClick = { preflight = true }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                shape = RoundedCornerShape(18.dp), color = Panel, border = BorderStroke(1.dp, Rule)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Mark.Search, Violet, 22)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text("Offline readiness", fontWeight = FontWeight.SemiBold)
                        Text("Check your model, library and storage", color = Quiet, fontSize = 13.sp)
                    }
                    Glyph(Mark.Next, Quiet, 16)
                }
            }
        }
    }
}

private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

@Composable
private fun RowScope.ModelTile(icon: Mark, label: String, name: String, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(16.dp),
        color = Panel, border = BorderStroke(1.dp, Rule)) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(icon, Violet, 17)
                Text(label, Modifier.weight(1f).padding(start = 7.dp), color = Quiet, fontSize = 13.sp)
                Glyph(Mark.Next, Quiet, 14)
            }
            Text(name, Modifier.padding(top = 5.dp), fontWeight = FontWeight.Medium, fontSize = 15.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Shortcut(icon: Mark, title: String, detail: String, last: Boolean = false, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 54.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, Violet, 20)
        Text(title, Modifier.weight(1f).padding(horizontal = 12.dp), fontSize = 15.sp)
        Text(detail, color = Quiet, fontSize = 13.sp, modifier = Modifier.weight(.95f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Spacer(Modifier.width(6.dp)); Glyph(Mark.Next, Quiet, 16)
    }
    if (!last) HorizontalDivider(Modifier.padding(start = 46.dp), color = Rule)
}
