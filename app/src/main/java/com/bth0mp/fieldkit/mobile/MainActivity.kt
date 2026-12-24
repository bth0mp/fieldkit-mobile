package com.bth0mp.fieldkit.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Violet = Color(0xffc4b7ff)
val Ink = Color(0xff070709)
private val Paper = Color.White
val Quiet = Color(0xffadadb9)
val Panel = Color(0xff151519)
internal val palette = darkColorScheme(
    primary = Violet, onPrimary = Ink, background = Ink, onBackground = Paper,
    surface = Ink, onSurface = Paper, onSurfaceVariant = Quiet, surfaceContainerHigh = Panel,
    outline = Color(0xff9d9aa8), outlineVariant = Rule, surfaceVariant = Soft, primaryContainer = Color(0xff353046),
    onPrimaryContainer = Violet
)

// Every activity draws Ink behind the bars regardless of the Android theme.
internal fun ComponentActivity.darkSurfaceBars() {
    val style = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
    enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
}

class MainActivity : ComponentActivity() {
    private val chat by viewModels<ChatModel>()
    private val books by viewModels<LibraryModel>()
    private val maps by viewModels<MapsModel>()
    private val model by viewModels<NotebookModel>()
    private val fire by viewModels<FireAttention>()

    override fun onUserInteraction() {
        super.onUserInteraction()
        fire.touched()
    }

    override fun onStop() {
        if (!isChangingConfigurations) {
            chat.pauseForLeaving()
            books.pauseForLeaving()
            // Unsaved chat and note text reaches storage only while Home draft recovery is on. The scan draft is
            // separate: Scan or import stores it by design and says so on its screen (docs/phase-16.md).
            model.keepOnStop(books.recovery.enabled)
        }
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        darkSurfaceBars()
        setContent {
            MaterialTheme(colorScheme = palette, shapes = Shapes(small = TopoShape, medium = TopoShape,
                large = TopoShape, extraLarge = TopoShape)) {
                Surface(Modifier.fillMaxSize()) {
                    // The screen timeout would stop the app, and a stop pauses downloads and index builds.
                    KeepScreenOn(chat.working || books.busy || books.downloads.current != null || books.pdfText.current != null)
                    val margin = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 392) 16.dp else 24.dp
                    Column(Modifier.fillMaxSize().topoContours().safeDrawingPadding().imePadding().padding(horizontal = margin)) {
                        val note = model.selected
                        val draft = model.draft
                        when {
                            draft != null -> Editor(model, draft, chat)
                            note != null -> Reader(model, note)
                            // Always shown: a notebook problem is reported in Notes, not in place of the app.
                            else -> CompositionLocalProvider(LocalFireAttention provides fire) {
                                Dashboard(model, model.notes, chat, books, maps)
                            }
                        }
                    }
                    ChatSheets(chat, books)
                    LeftWorkNotice(chat, books)
                    GuideMeteredQuestion(books.downloads)
                    model.error?.let {
                        AlertDialog(onDismissRequest = model::dismissError, text = { Text(it) },
                            confirmButton = { TextButton(onClick = model::dismissError) { Text("OK") } })
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = Violet, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, fontSize = 12.sp)
}

@Composable
fun ColumnScope.Notes(model: NotebookModel, notes: List<Note>, linkPlace: () -> Unit, back: () -> Unit) {
    val query = model.query
    val pinnedOnly = model.pinnedOnly
    val results = remember(notes, query, pinnedOnly) { noteResults(notes, query, pinnedOnly) }
    val open = model.notes != null
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 20.dp)) {
        item {
            Heading("Notes") { TextButton(onClick = back) { Text("Library") } }
            OutlinedButton(onClick = linkPlace) { Text("Link a place") }
        }
        model.kept?.let { name ->
            item { Text("Damaged file kept as $name in the app's private database folder.", color = Violet) }
        }
        reviewableDraft(model.notes, model.checkpoint)?.let { saved ->
            item { DraftReview(model, notes, saved) }
        }
        if (!open && model.checkpoint != null) item {
            Text("This notebook holds a saved draft. It can be reviewed when the notebook opens.", color = Quiet)
        }
        if (!open) item { NotebookProblemPanel(model) }
        else if (notes.isEmpty()) {
            item {
                Surface(color = Panel, shape = TopoShape) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Label("SAVED ON THIS PHONE")
                        Spacer(Modifier.height(14.dp))
                        Text("Keep a detail handy.", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        Text("Save a recipe, a repair tip or a line from a manual. Search brings you back to the exact line, even offline.", color = Quiet, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(query, { model.query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Search notes") }, shape = TopoShape,
                    trailingIcon = {
                        if (query.isNotEmpty()) TextButton(onClick = { model.query = "" }) { Text("Clear") }
                    })
            }
            item {
                FilterChip(selected = pinnedOnly, onClick = { model.pinnedOnly = !pinnedOnly },
                    label = { Text("Pinned only (${notes.count { it.pinned }})") },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            if (results.isEmpty()) item {
                Text(if (pinnedOnly) "No pinned matches. Turn off Pinned only and open a note to pin it."
                    else "No matching lines. Try a shorter phrase.", color = Quiet)
            }
            items(results, key = { it.first.id }) { (note, line) ->
                val lines = note.text.lineSequence()
                Surface(onClick = { model.select(note) }, color = Panel, shape = TopoShape) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val heading = if (note.pinned) "PINNED" else "NOTE"
                        Label("$heading  /  ${note.id}" + if (line == null) "" else "    LINE  $line")
                        val title = lines.first { it.isNotBlank() }
                        Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val preview = if (line != null) lines.elementAt(line - 1) else lines.filter { it.isNotBlank() }.drop(1).firstOrNull()
                        if (preview != null && preview != title) {
                            Text(preview, color = if (line == null) Quiet else Violet, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    if (!open) return
    NoteTransferAction(model)
    if (notes.size < NOTE_LIMIT) {
        Button(onClick = { model.draft = "" }, modifier = Modifier.padding(vertical = 14.dp).fillMaxWidth().heightIn(min = 58.dp)) {
            Text("New note", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    } else Text("Notebook full. Delete a note to add another.", Modifier.padding(vertical = 16.dp))
}

@Composable
private fun NotebookProblemPanel(model: NotebookModel) {
    var confirm by remember { mutableStateOf(false) }
    Surface(color = Panel, shape = TopoShape) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label("NOTEBOOK")
            when {
                model.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                model.problem == NotebookProblem.Newer -> Text("These notes were saved by a newer version of the app. " +
                    "Nothing was changed. Updating the app will open them.")
                model.problem == NotebookProblem.Damaged -> Text("The notebook file is damaged, so these notes cannot be " +
                    "opened. Nothing has been deleted. Retry first. If it still fails, start a new notebook. " +
                    "The damaged file is kept on this phone.")
                else -> Text("Could not open your notebook. Check free space and try again.")
            }
            OutlinedButton(onClick = model::load, enabled = !model.busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Retry")
            }
            if (model.problem == NotebookProblem.Damaged) {
                OutlinedButton(onClick = { confirm = true }, enabled = !model.busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("Start a new notebook") }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Start a new notebook?") },
        text = { Text("The damaged file is not deleted. It is renamed in the app's private database folder and kept " +
            "there. This app cannot open it. A new, empty notebook opens next.") },
        confirmButton = { TextButton(onClick = { confirm = false; model.startNewNotebook() }) { Text("Start new") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}

@Composable
private fun ColumnScope.Editor(model: NotebookModel, draft: String, chat: ChatModel) {
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(draft)) }
    var writing by remember { mutableStateOf<WritingRequest?>(null) }
    var discard by remember { mutableStateOf(false) }
    var rejected by remember(draft) { mutableStateOf(false) }
    val note = model.selected
    val changed = draft != note?.text.orEmpty()
    val valid = canSave(draft)
    fun close() {
        if (model.busy) return
        // Nothing left to keep: the draft the app wrote for this edit at an earlier stop goes with it.
        if (!changed) model.discardEdits() else discard = true
    }
    BackHandler { close() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = ::close) { Text("Close") }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Label(if (note == null) "NEW NOTE" else "EDIT NOTE ${note.id}")
        }
        TextShareAction("Share selection", !model.busy && draft.isNotBlank()) {
            val selection = field.selection
            if (model.busy || model.draft != field.text || model.selected != note) null
            else TextShare.selection(note, field.text, selection.start, selection.end)
        }
    }
    if (model.notes == null) {
        Text("Notes are not open, so this text cannot be saved yet.", color = Violet)
        TextButton(onClick = model::load, enabled = !model.busy) { Text("Retry") }
    }
    OutlinedTextField(field, {
        if (!model.busy && writing == null) {
            rejected = it.text.length > MAX_LENGTH
            if (!rejected) {
                field = it
                model.draft = it.text
            }
        }
    }, Modifier.fillMaxWidth().weight(1f),
        readOnly = model.busy, label = { Text("Write or paste text") },
        supportingText = { Text(when {
            rejected -> "Too long. Change not added (limit $MAX_LENGTH)."
            !valid && draft.isNotBlank() -> "Remove invalid characters before saving."
            else -> "${draft.length} / $MAX_LENGTH"
        }) }, isError = rejected || (!valid && draft.isNotBlank()))
    fun syncField(cursor: Int) {
        val text = model.draft ?: return
        field = androidx.compose.ui.text.input.TextFieldValue(text, androidx.compose.ui.text.TextRange(cursor.coerceIn(0, text.length)))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton({
            val selection = field.selection
            chat.refresh()
            writing = if (selection.collapsed) WritingRequest(note, field.text)
                else WritingRequest(note, field.text, selection.min, selection.max)
        }, enabled = valid && !model.busy) { Text("Writing help") }
        model.undoEdit?.let { edit ->
            TextButton({ model.undoWriting(); syncField(edit.request.end) }, enabled = !model.busy) { Text("Undo change") }
        }
    }
    writing?.let { request ->
        WritingDialog(chat, request, { writing = null }) { edit ->
            model.applyWriting(edit)
            syncField(request.start + edit.replacement.length)
        }
    }
    Button(onClick = model::save, enabled = valid && changed && !model.busy && model.notes != null,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp)) {
        Text(if (note == null) "Save note" else "Save changes")
    }
    if (discard) {
        val saved = model.checkpoint
        // A draft the app wrote for this same edit when it stopped is not "the saved draft" to warn about.
        // One it wrote for an earlier edit is: nothing replaces that unseen.
        val kept = saved.takeUnless(model::isOwn)
        AlertDialog(onDismissRequest = { discard = false }, title = { Text("Leave editor?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Keep one draft in the private, unencrypted notebook. Review it in Notes after restart. Discard edits loses only this session’s changes.")
                    if (saved != null && kept == null) Text("Discard edits also removes the draft the app saved for this edit when you left the app.", color = Quiet)
                    if (kept != null) {
                        Text("Keeping this draft will replace the saved draft below. This cannot be undone.", color = Violet)
                        Text(kept.body)
                    }
                }
            },
            confirmButton = {
                TextButton({ discard = false; model.park(note, draft, saved) },
                    enabled = valid && !model.busy && model.notes != null) {
                    Text(if (kept == null) "Keep draft" else "Replace saved draft")
                }
            },
            dismissButton = {
                Column {
                    TextButton({ discard = false }) { Text("Keep editing") }
                    TextButton({ model.discardEdits() }, enabled = !model.busy) { Text("Discard edits") }
                }
            })
    }
}

@Composable
private fun DraftReview(model: NotebookModel, notes: List<Note>, saved: EditorDraft) {
    var open by remember(saved) { mutableStateOf(false) }
    var deleting by remember(saved) { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !model.busy) {
        Text("Review saved draft")
    }
    if (!open) return
    if (deleting) {
        Confirm("Discard saved draft", { deleting = false }) {
            deleting = false
            model.discard(saved)
        }
        return
    }
    val copy = saved.noteId != null && saved.resume(notes, null) == null
    val edit = saved.resume(notes, null, asCopy = copy)
    fun close() { if (!model.busy) open = false }
    AlertDialog(onDismissRequest = ::close,
        title = { Text(saved.noteId?.let { "Draft for note $it" } ?: "New note draft") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (model.isAutomatic(saved)) "The app saved this draft when you left an unfinished edit. Opening or saving " +
                    "a note keeps it. It is removed once you resume it and then save or discard that edit."
                    else "Opening or saving a note keeps this separate draft until you discard or replace it.", color = Quiet)
                if (copy) Text("Original changed or missing. Open as a new note only.", color = Violet)
                if (edit == null) Text(if (notes.size >= 100) "Notebook full. Make room first." else "Invalid draft.")
                Text(saved.body)
                edit?.target?.let { Label("SAVED NOTE"); Text(it.text) }
            }
        },
        confirmButton = {
            TextButton({ model.resume(saved, copy) }, enabled = !model.busy && edit != null) {
                Text(if (copy) "Open as new" else "Resume editing")
            }
        },
        dismissButton = {
            Column {
                TextButton(::close, enabled = !model.busy) { Text("Close") }
                TextButton({ deleting = true }, enabled = !model.busy) { Text("Discard saved draft") }
            }
        })
}

@Composable
private fun ColumnScope.Reader(model: NotebookModel, note: Note) {
    var deleting by remember { mutableStateOf(false) }
    fun close() { model.select(null) }
    BackHandler { close() }
    val match = matchingLine(note.text, model.query)
    val lines = remember(note) { note.text.lines() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = ::close) { Text("Back") }
        Text(if (match == null) "Note ${note.id}" else "Line $match", Modifier.weight(1f), color = Violet)
        TextShareAction("Share saved note", !model.busy) {
            if (model.busy || model.selected != note || model.draft != null) null else TextShare.saved(note)
        }
        TextButton(onClick = { deleting = true }, enabled = !model.busy) { Text("Delete") }
    }
    TextButton(onClick = { model.togglePin(note) }, enabled = !model.busy,
        modifier = Modifier.heightIn(min = 48.dp)) { Text(if (note.pinned) "Unpin note" else "Pin note") }
    LazyColumn(Modifier.weight(1f), state = rememberLazyListState((match ?: 1) - 1),
        contentPadding = PaddingValues(vertical = 16.dp)) {
        itemsIndexed(lines) { index, text ->
            val selected = index + 1 == match
            Row(Modifier.fillMaxWidth().background(if (selected) Violet else Ink, TopoShape).padding(12.dp)) {
                Text((index + 1).toString(), Modifier.widthIn(min = 36.dp), color = if (selected) Ink else Quiet)
                Text(text, color = if (selected) Ink else Paper, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { model.edit(note) },
            enabled = !model.busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Edit") }
        if (note.revision > 0) OutlinedButton(onClick = model::previewPrevious, enabled = !model.busy,
            modifier = Modifier.weight(2f).heightIn(min = 48.dp)) { Text("Previous version") }
    }
    NoteTransferAction(model)
    model.previous?.let { previous ->
        AlertDialog(onDismissRequest = model::cancelPreview,
            title = { Text("Previous version") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Restore to swap versions. You can swap back until your next edit.", color = Violet)
                    Text(previous)
                    Label("CURRENT VERSION")
                    Text(note.text)
                }
            },
            confirmButton = { TextButton(onClick = model::restore, enabled = !model.busy) { Text("Restore") } },
            dismissButton = { TextButton(onClick = model::cancelPreview, enabled = !model.busy) { Text("Cancel") } })
    }
    if (deleting) Confirm(if (note.revision > 0) "Delete both versions" else "Delete note", { deleting = false }) {
        deleting = false
        model.delete()
    }
}

@Composable
private fun Confirm(action: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text("$action?") }, text = { Text("This cannot be undone.") },
        confirmButton = { TextButton(onClick = confirm) { Text(action) } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}
