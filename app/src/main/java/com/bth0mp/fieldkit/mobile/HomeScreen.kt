package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.HomeScreen(chat: ChatModel, books: LibraryModel, notes: Int, go: (Page) -> Unit) {
    fun library(search: Boolean = false) {
        if (!books.busy) {
            books.showIndex(search)
        }
        go(Page.Library)
    }
    fun models() {
        chat.clearSearch(); chat.keywords = ""
        go(Page.Models)
    }
    val pager = rememberPagerState { 4 }
    val scope = rememberCoroutineScope()
    val active = chat.active
    val transfer = chat.downloading
    val openChat = chat.busy || chat.thread.turns.isNotEmpty() || chat.draft.isNotEmpty() || chat.source != null
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { FireBanner { library(true) } }
        item {
            HorizontalPager(pager, pageSpacing = 10.dp, modifier = Modifier.fillMaxWidth()) { page ->
                when (page) {
                    0 -> Feature(Mark.Chats, when {
                        openChat -> "Continue chat"
                        active == null -> "Choose a model"
                        else -> "Start a chat"
                    }, if (active == null && !openChat) "Find a model for this phone" else "Ask a question offline", Violet) {
                        if (active == null && !openChat) models() else go(Page.Chats)
                    }
                    1 -> Feature(Mark.Book, "Search the library", "Find a guide or Kiwix file", Color(0xff9ad9d6)) { library(true) }
                    2 -> Feature(Mark.Photo, "Create an image", "Turn a description into a picture", Color(0xffffbd8e)) { go(Page.Images) }
                    else -> Feature(Mark.Compose, "Open notes", "Write or find a saved note", Color(0xffb5cbff)) { go(Page.Notes) }
                }
            }
            Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.Center) {
                repeat(pager.pageCount) { i ->
                    val current = pager.currentPage == i
                    Box(Modifier.width(48.dp).fillMaxHeight().semantics { selected = current; contentDescription = "Shortcut ${i+1} of ${pager.pageCount}" }
                        .clickable { scope.launch { pager.animateScrollToPage(i) } }, contentAlignment = Alignment.Center) {
                        Spacer(Modifier.size(if (current) 21.dp else 6.dp, 6.dp).background(if (current) Violet else Color(0xff49474f), CircleShape))
                    }
                }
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
                    if (chat.pictureReady) go(Page.Images) else models()
                }
            }
            if (transfer != null) TextButton(onClick = ::models) { Text("Downloading ${transfer.name}  ·  ${chat.percent}%") }
        }
        item {
            Text("On this phone", Modifier.padding(top = 18.dp, bottom = 13.dp), fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
            Column(Modifier.clip(RoundedCornerShape(20.dp)).background(Panel)) {
                Shortcut(Mark.History, "Chat history", if (chat.busy) "Reply in progress" else count(chat.history.size, "chat")) {
                    go(Page.Chats); if (!chat.busy) chat.recent = true
                }
                Shortcut(Mark.Book, "Offline library", count(books.files.size + books.linked.size, "file") + " · " + count(guides.size, "guide")) { library() }
                Shortcut(Mark.Compose, "Notes", count(notes, "note")) { go(Page.Notes) }
                Shortcut(Mark.Photo, "Images", when {
                    chat.rendering -> "Creating…"
                    chat.bitmap != null -> "Latest image"
                    else -> "Create image"
                }, last = true) { go(Page.Images) }
            }
        }
    }
}

private fun count(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

@Composable
private fun Feature(icon: Mark, title: String, sub: String, accent: Color, open: () -> Unit) {
    val shape = RoundedCornerShape(21.dp)
    Row(Modifier.fillMaxWidth().heightIn(min = 116.dp).clip(shape)
        .background(Brush.linearGradient(listOf(accent.copy(.17f), Panel)))
        .border(1.dp, accent.copy(.21f), shape).clickable(onClick = open).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Glyph(icon, accent, 24)
            Spacer(Modifier.height(9.dp))
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 21.sp)
            Text(sub, color = Color(0xffc6c3ce), fontSize = 14.sp)
        }
        Box(Modifier.size(42.dp).background(accent, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(Mark.Next, Ink, 22)
        }
    }
}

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