package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AskPanel(chat: ChatModel, books: LibraryModel, notes: NotebookModel, go: (Page) -> Unit) {
    val home = books.home
    val mode = home.mode
    val focus = LocalFocusManager.current
    val full = (notes.notes?.size ?: 0) >= 100
    val hint = when {
        home.input.length > mode.limit -> "Limit: ${mode.limit} characters"
        mode == HomeMode.Chat && chat.busy -> "Reply in progress"
        mode == HomeMode.Chat && chat.rendering -> "Creating an image"
        mode == HomeMode.Chat && chat.importing -> "Import in progress"
        mode == HomeMode.Chat && chat.downloading != null && chat.downloading !in catalog -> "Download in progress"
        mode == HomeMode.Library && books.busy -> "Opening a file…"
        mode == HomeMode.Image && chat.rendering -> "Creating an image"
        mode == HomeMode.Note && notes.busy -> "Updating notes…"
        mode == HomeMode.Note && full -> "Notebook full"
        else -> null
    }
    val work = chat.work
    var conflict by remember(mode, work) { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf<LocalModel?>(null) }
    val transfer = chat.downloading
    // With a model installed, a question goes to it even while another file downloads.
    val choose = mode == HomeMode.Chat && chat.active == null
    val waiting = home.waitingFor.takeIf { mode == HomeMode.Chat }
    if (choosing) FirstQuestion(home, chat, joining) { choosing = false }
    fun submit(replace: Boolean = false) {
        if (!home.ready || hint != null || home.mode != mode) return
        focus.clearFocus()
        when (mode) {
            HomeMode.Chat -> {
                if (home.waitingFor != null) return
                if (choose) {
                    chat.refresh()
                    joining = transfer
                    choosing = true
                    return
                }
                if (!chat.engineIdle || chat.active == null || chat.organizing) return
                if (!replace && work.occupied) {
                    conflict = true
                    return
                }
                if (!chat.open(discard = work.takeIf { replace })) return
                chat.draft = home.input
                chat.source = home.attachment
                home.consume()
                go(Page.Chats)
                chat.send()
            }
            HomeMode.Library -> {
                books.showIndex(false)
                books.query = home.input.trim()
                go(Page.Library)
            }
            HomeMode.Image -> {
                if (!replace && chat.description.isNotBlank() && chat.description != home.input) {
                    conflict = true
                    return
                }
                chat.description = home.input
                home.consume()
                go(Page.Images)
            }
            HomeMode.Note -> {
                if (!replace && home.replacesNote(notes.draft)) {
                    conflict = true
                    return
                }
                notes.draft = home.input
                home.consume()
                go(Page.Notes)
            }
        }
    }
    var lookup by remember { mutableStateOf<String?>(null) }
    lookup?.let { question ->
        EvidenceSheet(question, books, notes.notes.orEmpty(), chat.active != null, { lookup = null },
            savePassages = { passage ->
                if (home.mode == HomeMode.Chat && home.input == question && home.attachment == null &&
                    home.waitingFor == null && chat.keepPassages(question, passage)) {
                    lookup = null
                    go(Page.Chats)
                }
            }) { passage ->
            lookup = null
            if (mode == HomeMode.Chat && home.input == question && home.attachment == null && hint == null) {
                home.attach(passage)
                submit()
            }
        }
    }
    if (conflict) {
        val (title, message) = when (mode) {
            HomeMode.Image -> "Replace image prompt?" to "Images already has a description."
            HomeMode.Note -> "Replace note draft?" to "Notes has an unsaved draft. Replacing it will discard that text."
            else -> "Replace chat draft?" to "Starting a new chat will discard the unsent draft or attachment in Chats."
        }
        AlertDialog(onDismissRequest = { conflict = false },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = { TextButton({ conflict = false; submit(true) }) { Text("Replace") } },
            dismissButton = { TextButton({ conflict = false }) { Text("Cancel") } })
    }
    val compactTabs = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    Surface(Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 7.dp), color = Panel,
        shape = RoundedCornerShape(21.dp), border = BorderStroke(1.dp, Color(0xff514961))) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), maxItemsInEachRow = if (compactTabs) 2 else 4) {
                HomeMode.entries.forEach { tab ->
                    val selected = mode == tab
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected, role = Role.Tab) {
                        if (!selected) { focus.clearFocus(); home.mode = tab }
                    }, contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().background(if (selected) Color(0xff353046) else Color.Transparent,
                            RoundedCornerShape(13.dp)).padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                            Text(tab.name, color = if (selected) Violet else Quiet, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
            key(mode) {
                val multiline = mode == HomeMode.Note || mode == HomeMode.Image
                BasicTextField(home.input, { home.input = it }, Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                    .semantics { contentDescription = mode.prompt },
                    singleLine = !multiline, maxLines = if (multiline) 4 else 1,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White, fontSize = 18.sp),
                    cursorBrush = SolidColor(Violet),
                    keyboardOptions = KeyboardOptions(imeAction = when (mode) {
                        HomeMode.Chat -> if (waiting == null) ImeAction.Send else ImeAction.Done
                        HomeMode.Library -> ImeAction.Search
                        else -> ImeAction.Default
                    }), keyboardActions = KeyboardActions(onSend = { submit() }, onSearch = { submit() }),
                    decorationBox = { field ->
                        Box(Modifier.heightIn(min = 48.dp).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
                            if (home.input.isEmpty()) Text(mode.prompt, fontSize = 18.sp, color = Quiet)
                            field()
                        }
                    })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(end = 8.dp)) {
                    when {
                        hint != null -> Text(hint, fontSize = 13.sp, color = Violet)
                        mode == HomeMode.Chat -> FlowRow(verticalArrangement = Arrangement.Center) {
                            GuideChip(books, go)
                            if (home.attachment == null && waiting == null) TextButton(onClick = {
                                focus.clearFocus()
                                lookup = home.input
                            }, enabled = home.ready && !books.busy, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Text(if (books.searchFiles == null) "Ask library" else "Ask library · all files", fontSize = 13.sp)
                            }
                        }
                        else -> Text(when (mode) {
                            HomeMode.Library -> books.searchFiles?.let { "Selected files only (${it.size})" } ?: "Search on this phone"
                            HomeMode.Image -> "Review before generating"
                            else -> "Review before saving"
                        }, color = Quiet, fontSize = 13.sp)
                    }
                }
                val action = if (choose) "Choose model" else mode.action
                if (waiting == null) FilledIconButton({ submit() }, Modifier.size(48.dp).semantics { contentDescription = action },
                    enabled = home.ready && hint == null, colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Violet, disabledContainerColor = Violet.copy(alpha = .72f))) {
                    Glyph(when (mode) {
                        HomeMode.Chat -> Mark.Up
                        HomeMode.Library -> Mark.Search
                        else -> Mark.Next
                    }, Ink, 22)
                }
            }
            if (waiting != null) WaitingQuestion(home, chat, waiting) {
                focus.clearFocus()
                go(Page.Chats)
            }
        }
    }
}

@Composable
private fun GuideChip(books: LibraryModel, go: (Page) -> Unit) {
    val source = books.home.attachment
    Row(Modifier.heightIn(min = 48.dp).clickable(enabled = source != null || !books.busy,
        onClickLabel = if (source == null) "Choose a guide" else "Detach guide", role = Role.Button) {
        if (source == null) {
            books.showIndex(false)
            books.attaching = true
            go(Page.Library)
        } else books.home.attach(null)
    }, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(13.dp)).background(Color(0xff222229)).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (source == null) Mark.Plus else Mark.Close, Violet, 17)
            Spacer(Modifier.width(6.dp))
            Text(source?.title ?: "Attach a guide", color = Violet, fontSize = 13.sp, lineHeight = 18.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
