package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.viewModelScope

val Rule = Color(0xff29292f)
val Soft = Color(0xff201f27)

enum class Mark(val d: String) {
    Mic("M9 6A3 3 0 0 1 15 6V11A3 3 0 0 1 9 11ZM5 11A7 7 0 0 0 19 11M12 18V21M9 21H15"),
    Home("M3 10L12 3L21 10V19Q21 21 19 21H15V14H9V21H5Q3 21 3 19Z"),
    Next("M9 6L15 12L9 18"),
    Copy("M9 9H20V21H9ZM15 6V3H4V15H6"),
    Share("M7 11L16 6M7 13L16 18M3 12A2 2 0 1 0 7 12A2 2 0 1 0 3 12M16 5A2 2 0 1 0 20 5A2 2 0 1 0 16 5M16 19A2 2 0 1 0 20 19A2 2 0 1 0 16 19"),
    Retry("M4 11A8 8 0 1 1 6 17M4 5V11H10"),
    Tune("M3 7H6M10 7H21M3 17H14M18 17H21M6 7A2 2 0 1 0 10 7A2 2 0 1 0 6 7M14 17A2 2 0 1 0 18 17A2 2 0 1 0 14 17"),
    Photo("M6 3H18Q21 3 21 6V18Q21 21 18 21H6Q3 21 3 18V6Q3 3 6 3ZM3 17L9 11L13 15L16 12L21 17M16 7A1 1 0 1 0 16 9A1 1 0 1 0 16 7"),
    Models("M12 3L22 8L12 13L2 8ZM2 12L12 17L22 12M2 16L12 21L22 16"),
    Chats("M8 4H16Q21 4 21 9V13Q21 18 16 18H10L4 21L5 17Q3 16 3 13V9Q3 4 8 4ZM8 10H16M8 13.5H13"),
    Library("M4 4V20M8 4V20M12 6V20M15 5L20 20"),
    Tools("M4 8V5Q4 3 6 3H9Q11 3 11 5V8Q11 10 9 10H6Q4 10 4 8ZM15 7H21M18 4V10M4 17H10M7 14V20M14 17A3.5 3.5 0 1 0 21 17A3.5 3.5 0 1 0 14 17"),
    History("M3 10A9 9 0 1 1 4 17M3 5V10H8M12 7V12L15 14"),
    Compose("M13 4H6Q3 4 3 7V18Q3 21 6 21H17Q20 21 20 18V11M9 15L10 11L18 3Q19 2 20 3L21 4Q22 5 21 6L13 14Z"),
    Down("M6 9L12 15L18 9"), Up("M12 20V4M5 11L12 4L19 11"),
    Download("M12 3V15M7 10L12 15L17 10M4 16V19Q4 21 6 21H18Q20 21 20 19V16"),
    Tick("M4 13L10 19L20 5"), Close("M6 6L18 18M6 18L18 6"),
    Book("M12 6Q6 3 2 5V19Q6 17 12 20Q18 17 22 19V5Q18 3 12 6V20"),
    Plus("M5 12H19M12 5V19"), Stop("M6 6H18V18H6Z"),
    Search("M18 10.5A7.5 7.5 0 1 0 3 10.5A7.5 7.5 0 1 0 18 10.5M16 16L21 21"),
    Back("M20 12H4M11 5L4 12L11 19")
}

@Composable
fun Glyph(mark: Mark, tint: Color = LocalContentColor.current, size: Int = 23) {
    val path = remember(mark) { PathParser().parsePathString(mark.d).toPath() }
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, tint, style = Stroke(1.7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Action(mark: Mark, desc: String, enabled: Boolean = true, act: () -> Unit) {
    IconButton(act, Modifier.semantics { contentDescription = desc }, enabled = enabled) { Glyph(mark) }
}

@Composable
fun Heading(text: String, buttons: @Composable RowScope.() -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 68.dp)) {
        if (maxWidth.value / LocalDensity.current.fontScale < 310f) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                TopoTitle(text, size = 30)
                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, content = buttons)
            }
        } else {
            Row(Modifier.fillMaxWidth().align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
                TopoTitle(text, Modifier.weight(1f))
                buttons()
            }
        }
    }
}

// The Reply settings sheet is drawn only when it is open and its holder exists.
internal fun showsReplySettings(open: Boolean, holder: Any?): Boolean = open && holder != null

// A reply is ready when its run added a turn and no stop is waiting for a choice.
internal fun replyReady(started: Int?, now: Int, stopped: Boolean): Boolean = started != null && now > started && !stopped

// What the announcement remembers: the chat, and the turn count when its run began.
internal data class ReplyAnnounce(val chat: String = "", val started: Int? = null)
internal class AnnounceStep(val state: ReplyAnnounce, val announce: Boolean)
internal fun announceStep(state: ReplyAnnounce, chat: String, busy: Boolean, turns: Int, stopWaiting: Boolean): AnnounceStep {
    val run = if (state.chat == chat) state else ReplyAnnounce(chat)
    if (busy) return AnnounceStep(ReplyAnnounce(chat, run.started ?: turns), false)
    if (stopWaiting) return AnnounceStep(run, false)
    return AnnounceStep(ReplyAnnounce(chat), replyReady(run.started, turns, stopped = false))
}

// One polite announcement when a reply finishes. Streamed words are never announced.
@Composable
internal fun ReplyReadyNote(vm: ChatModel) {
    var memory by remember { mutableStateOf(ReplyAnnounce()) }
    var note by remember { mutableStateOf("") }
    LaunchedEffect(vm.thread.id, vm.busy, vm.thread.turns.size, vm.stopped != null) {
        val step = announceStep(memory, vm.thread.id, vm.busy, vm.thread.turns.size, vm.stopped != null)
        memory = step.state
        if (vm.busy) note = "" else if (step.announce) note = "Reply ready."
    }
    Box(Modifier.size(1.dp).semantics { liveRegion = LiveRegionMode.Polite }) { Text(note, color = Color.Transparent) }
}

// Lines the message field may grow to. The keyboard or large type gets four.
internal fun composerLines(compact: Boolean, keyboardOrLargeType: Boolean): Int =
    if (keyboardOrLargeType) 4 else if (compact) 1 else 3

@Composable
fun ColumnScope.Chats(vm: ChatModel, books: LibraryModel, notes: List<Note>?, images: () -> Unit, compact: Boolean, library: () -> Unit) {
    SecureWhileTemporary(vm.temporary)
    ReplyReadyNote(vm)
    val list = key(vm.thread.id) { rememberLazyListState() }
    val turns = vm.thread.turns
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var controls by rememberSaveable { mutableStateOf(false) }
    var showMic by remember(vm.thread.id) { mutableStateOf(false) }
    var imageMenu by remember { mutableStateOf(false) }
    var photo by rememberSaveable(vm.thread.id) { mutableStateOf(false) }
    if (photo) vm.photoQuestion?.let { held -> PhotoDialog(vm, held) { photo = false } }
    // Interrupted generation belongs to the chat's partial-answer prompt, not a second mic dialog.
    if (showMic && vm.stopped != null) LaunchedEffect(vm.stopped) { showMic = false }
    else if (showMic) DictationDialog(vm) { showMic = false }
    val settings = vm.replyEdit
    // The only way to open the sheet. It creates the holder that the sheet needs.
    fun openSettings() {
        vm.replyEdit = vm.replyEdit?.takeIf { it.resumes(vm.active, vm.options, vm.activePreset) }
            ?: ReplyEdit(vm.active, vm.options, vm.activePreset)
        controls = true
    }
    if (settings != null && showsReplySettings(controls, settings)) ReplyControls(vm, settings, { controls = false }) { controls = false; vm.replyEdit = null }
    val work = vm.work
    var starting by remember(work) { mutableStateOf(false) }
    if (starting) DiscardChatWork("Start a new chat?", "Discard and start", { starting = false }) {
        vm.open(discard = work)
    }
    var ending by remember(vm.temporary) { mutableStateOf(false) }
    var historyAfter by remember { mutableStateOf(false) }
    var newAfter by remember { mutableStateOf(false) }
    fun end(history: Boolean = false, fresh: Boolean = false) { historyAfter = history; newAfter = fresh; ending = true }
    if (ending) EndTemporary(vm, { ending = false }) {
        if (newAfter) vm.open() else vm.recent = historyAfter
    }
    if (vm.temporary) vm.stopped?.let { StopChoice(vm, it) }
    if (vm.reviewing) vm.active?.let { ReplyPreview(vm, it) }
    if (!vm.temporary) vm.memoryPanel?.let { panel -> key(panel) { panel.Show(vm.viewModelScope) { vm.showMemory(null) } } }
    val project = vm.thread.project
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val largeType = LocalDensity.current.fontScale > 1.25f
    // Allow the heading and privacy actions to use separate rows at large font sizes.
    val headerLimit = when {
        compact -> 90.dp
        largeType -> 300.dp
        else -> 220.dp
    }
    if (!typing && !(compact && vm.busy)) Column(
        Modifier.heightIn(max = headerLimit).verticalScroll(rememberScrollState())
    ) {
        Heading(if (vm.temporary) "Temporary" else "Chats") {
            if (!vm.temporary) Action(Mark.Tune, "Reply settings", !vm.busy) { openSettings() }
            if (!vm.temporary) Box {
                Action(Mark.Photo, "Photo questions and image creation", vm.engineIdle) { imageMenu = true }
                DropdownMenu(expanded = imageMenu, onDismissRequest = { imageMenu = false }) {
                    DropdownMenuItem(text = { Text("Ask about a photo") }, onClick = {
                        imageMenu = false; focus.clearFocus()
                        vm.photoQuestion = vm.photoQuestion ?: PhotoQuestion()
                        photo = true
                    })
                    DropdownMenuItem(text = { Text("Create image") }, onClick = { imageMenu = false; images() })
                }
            }
            Action(Mark.History, "Chat history", !vm.busy) { if (vm.temporary) end(true) else vm.recent = true }
            Action(Mark.Compose, "New chat", !vm.busy && !vm.organizing && (vm.temporary || turns.isNotEmpty() || work.occupied)) {
                if (vm.temporary) end(fresh = true) else if (work.occupied) starting = true else vm.open()
            }
        }
        Surface(onClick = { vm.models = ModelTab.Text }, color = Panel, enabled = !vm.busy,
            shape = TopoShape, border = BorderStroke(1.dp, Rule)) {
            Row(Modifier.padding(horizontal = 14.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(if (vm.active == null) Quiet else Violet, CircleShape))
                Spacer(Modifier.width(10.dp))
                // The model that answers. A transfer shows here only when no model is installed yet;
                // otherwise its progress is in the line above the page.
                Text(vm.active?.name ?: when {
                    vm.importing -> "Importing  ${transferStatus(vm.percent, false)}"
                    vm.downloading != null -> "Downloading  ${transferStatus(vm.percent, vm.pausing)}"
                    else -> "Choose model"
                },
                    Modifier.weight(1f), style = TopoMeta, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (vm.active != null && !largeType) Text(if (vm.activePreset == null) "Local" else "Local · Preset", Modifier.padding(end = 10.dp), color = Quiet, fontSize = 13.sp)
                Glyph(Mark.Down, Quiet, 18)
            }
        }
        if (project.isNotBlank()) {
            val mode = if (project in vm.rules.entries) "Project instruction active" else "Using defaults"
            TextButton({ openSettings() }, enabled = !vm.busy && !vm.organizing) {
                Text("$mode · $project", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ChatContextBar(vm, largeType) { end() }
    }
    if (turns.isEmpty() && !vm.busy) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Campfire(vm.lightMode, vm.appearance.reduced)
                TopoTitle("Fieldkit AI", size = 28)
                Spacer(Modifier.height(6.dp))
                Text(if (vm.active == null) "Choose a model to chat offline." else "Your chats stay on this phone.", color = Quiet, fontSize = 15.sp)
            }
        }
    } else {
        val jump = vm.historyJump
        val readAnswer = key(vm.thread.id, turns, vm.busy, vm.recent, showMic) { SpeechControls() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(vertical = 18.dp)) {
            itemsIndexed(turns) { index, turn ->
                if (index == jump) Text("Search result  ·  Turn ${index + 1}", color = Violet, fontSize = 13.sp)
                Exchange(turn, books, notes, vm, index) { TurnButtons(vm, index, turn, readAnswer, books, notes) }
            }
            if (vm.busy) item {
                Exchange(Turn(vm.pending, vm.streaming.ifEmpty { "Thinking…" }, vm.active?.name.orEmpty(),
                    vm.source?.title.orEmpty()), books, notes, vm, generating = true)
            }
            item { Spacer(Modifier.height(1.dp)) }
        }
        ReadingControls(list, vm.thread.id, jump, vm.recent, vm.busy)
    }
    if (!vm.busy) vm.source?.let { packet ->
        var preview by remember(packet) { mutableStateOf(false) }
        if (preview) SourceDialog(packet.snapshot(vm.draft, vm.thread.project), books, notes,
            notesApply = vm.thread.project.isEmpty()) { preview = false }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(Mark.Book, Violet, 18)
            TextButton({ preview = true }, Modifier.weight(1f)) {
                Text("Review · ${packet.title}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Action(Mark.Close, "Detach passage", !vm.busy) { vm.source = null }
        }
    }
    if (vm.busy) {
        Button(onClick = vm::stop, enabled = vm.canStop, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Glyph(Mark.Stop, size = 20)
            Spacer(Modifier.width(8.dp))
            Text(replyButtonLabel(vm.canStop, vm.savingReply, vm.stopped != null, vm.unsaved != null))
        }
        return
    }
    if (vm.rendering && !vm.temporary) TextButton(onClick = images) { Text("Creating image…") }
    if (vm.draft.length > 1500) Text("Limit: 1,500 characters", color = Violet, maxLines = 1)
    // Send is off while other model work runs. Say which, next to the field, also with the keyboard open.
    else if (vm.draft.isNotBlank() && !(vm.rendering && !vm.temporary)) vm.sendWait?.let { Text(it, color = Quiet, fontSize = 13.sp) }
    // Text that draft recovery put back after a restart. It was never sent, or its reply was never saved.
    if (vm.restored) Text("Restored by draft recovery. Not sent.", color = Quiet, fontSize = 13.sp)
    val tight = compact || typing || largeType
    Surface(color = Panel, shape = TopoShape, border = BorderStroke(1.dp, Rule),
        modifier = Modifier.padding(vertical = if (tight) 2.dp else 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(7.dp).semantics { isTraversalGroup = true }, verticalAlignment = Alignment.Bottom) {
            if (vm.temporary) Spacer(Modifier.width(14.dp))
            else if (project.isBlank()) Action(Mark.Book, "Search library", !vm.busy, library)
            else key(vm.thread.id, project) { ProjectFilesButton(vm, books, project) }
            androidx.compose.foundation.text.BasicTextField(vm.draft, { if (!vm.busy && !vm.reviewing && vm.thread.id == work.id) vm.draft = it },
                Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Chat message" }
                    .padding(vertical = if (tight) 5.dp else 13.dp),
                maxLines = composerLines(compact, typing || largeType), readOnly = vm.organizing || vm.reviewing,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
                cursorBrush = SolidColor(Violet), decorationBox = { inner ->
                    Box { if (vm.draft.isEmpty()) Text("Message", Modifier.clearAndSetSemantics {}, color = Quiet, maxLines = 1); inner() }
                })
            if (!vm.temporary) Action(Mark.Mic, "Dictate or start a voice session", vm.engineIdle && !vm.reviewing) {
                focus.clearFocus()
                showMic = true
            }
            val enabled = vm.engineIdle && vm.draft.isNotBlank() && vm.draft.length <= 1500
            FilledIconButton(onClick = { focus.clearFocus(); vm.send() }, enabled = enabled,
                modifier = Modifier.semantics { contentDescription = "Send" }, shape = TopoShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Violet, disabledContainerColor = Soft)) {
                Glyph(Mark.Up, if (enabled) Ink else Quiet, 21)
            }
        }
    }
}

@Composable
private fun ChatText(temporary: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    if (temporary) Box(modifier) { content() } else SelectionContainer(modifier, content)
}

@Composable
private fun Exchange(turn: Turn, books: LibraryModel, notes: List<Note>?, vm: ChatModel, index: Int = -1,
                     generating: Boolean = false, actions: @Composable () -> Unit = {}) {
    val appearance = vm.appearance
    val temporary = vm.temporary
    val body = chatBodyStyle(appearance.large)
    Column(Modifier.fillMaxWidth().semantics { isTraversalGroup = true }) {
        var reading by rememberSaveable(turn.question, turn.reference) { mutableStateOf(false) }
        if (turn.excerpt.isNotEmpty()) {
            TextButton(onClick = { reading = true }, modifier = Modifier.align(Alignment.End).semantics {
                contentDescription = "Open saved evidence: ${turn.reference}"
            }) {
                Glyph(Mark.Book, Violet, 17)
                Spacer(Modifier.width(8.dp))
                Text("SOURCES · ${turn.reference}", style = TopoLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else if (turn.reference.isNotEmpty()) Text(turn.reference, Modifier.align(Alignment.End), color = Quiet, fontSize = 13.sp)
        if (reading && !temporary && !vm.reviewing) {
            SourceDialog(turn, books, notes, notesApply = vm.thread.project.isEmpty(), vm, index) { reading = false }
        }
        ChatText(temporary, Modifier.align(Alignment.End).padding(start = 34.dp, top = 6.dp, bottom = 14.dp)
            .background(Soft, TopoShape).padding(horizontal = 18.dp, vertical = 14.dp)) { Text(turn.question, style = body) }
        if (turn.passagesOnly) {
            Text(passageLabel(true), color = Violet, style = TopoMeta, modifier = Modifier.semantics { heading() })
            PassageCards(turn)
            OutlinedButton({ reading = true }, Modifier.padding(top = 12.dp).heightIn(min = 48.dp),
                shape = TopoShape, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                Text("SOURCES · OPEN ORIGINALS OR REUSE", style = TopoLabel)
            }
            Spacer(Modifier.height(14.dp))
            return@Column
        }
        if (turn.partialSearch) Text("Partial search · question or results limited", color = Violet)
        if (turn.excerpt.isNotEmpty()) Text("Unverified model commentary · citations aren’t proof", color = Quiet)
        Text(if (turn.partial) "Partial answer · ${turn.model}" else turn.model,
            Modifier.padding(top = 6.dp, bottom = 6.dp).semantics { heading() }, color = Violet, style = TopoMeta)
        if (generating) {
            // Expose one stable status, not a new accessible text node per token.
            Box(Modifier.clearAndSetSemantics { contentDescription = "Reply in progress" }) {
                Text(turn.answer, style = body)
            }
        } else ChatText(temporary) {
            if (appearance.formatted) Text(remember(turn.answer) { responseText(turn.answer) }, style = body)
            else Text(turn.answer, style = body)
        }
        remember(turn) { turn.sourceNotice() }?.let { notice ->
            Surface(onClick = { reading = true }, shape = TopoShape, color = Soft,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth()) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Mark.Book, Violet, 18)
                    Text(notice, Modifier.weight(1f).padding(horizontal = 10.dp), fontSize = 13.sp, lineHeight = 18.sp)
                    Glyph(Mark.Next, Quiet, 16)
                }
            }
        }
        actions()
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SpeechControls(): (String) -> Unit {
    var pending by remember { mutableStateOf<String?>(null) }
    pending?.let { answer -> SpeechDialog(answer, false) { pending = null } }
    return { answer -> pending = answer }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TurnButtons(vm: ChatModel, index: Int, turn: Turn, readAnswer: (String) -> Unit,
                        books: LibraryModel, notes: List<Note>?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var prompt by remember(turn) { mutableStateOf<Boolean?>(null) }
    val ready = !vm.busy && vm.source == null && vm.draft.isEmpty()
    if (turn.details.isNotBlank()) Text(turn.details, color = Quiet, fontSize = 12.sp, lineHeight = 16.sp)
    if (vm.temporary || vm.reviewing) return
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        if (vm.thread.project.isNotBlank()) TextButton({
            vm.showMemory(MemoryPanel(vm.thread.project, turn.question + "\n\n" + turn.labeledAnswer))
        }, enabled = !vm.busy && !vm.organizing) { Text("Remember in this project") }
        TextButton(onClick = { readAnswer(turn.labeledAnswer) }, enabled = !vm.busy && turn.answer.isNotBlank()) {
            Text("Read aloud")
        }
        CompositionLocalProvider(LocalContentColor provides Quiet) {
            TextShareAction("Share answer", !vm.busy && turn.answer.isNotBlank()) {
                val thread = vm.thread
                if (vm.busy || thread.temporary || thread.turns.getOrNull(index) != turn) null
                else TextShare.answer(thread.id, index, turn)
            }
            Action(Mark.Copy, "Copy answer") {
                try {
                    val clip = android.content.ClipData.newPlainText(turn.answerLabel, turn.labeledAnswer)
                    if (sensitiveClip(android.os.Build.VERSION.SDK_INT)) clip.description.extras =
                        android.os.PersistableBundle().apply { putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true) }
                    context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
                } catch (_: RuntimeException) { vm.error = "Could not copy this answer." }
            }
            Action(Mark.Compose, "Edit in new chat", ready) { prompt = false }
            Action(Mark.Retry, "Retry in new chat", ready && !vm.rendering && vm.downloading == null && vm.active != null) { prompt = true }
        }
    }
    prompt?.let { retry ->
        AlertDialog(onDismissRequest = { prompt = null },
            title = { Text(if (retry) "Retry in new chat?" else "Edit in new chat?") },
            text = { Text("Destination: ${vm.thread.project.ifEmpty { "No project" }}. " +
                "Keep the original chat and copy earlier turns. Only eligible saved passages are attached." +
                (if (retry) " Review context before sending to ${vm.active?.name}." else " Review the question before sending it.") +
                (noteSourcesNotice(notes, turn.excerpt.isNotEmpty() && vm.thread.project.isEmpty())?.let { " $it" } ?: "")) },
            confirmButton = { TextButton({
                prompt = null
                if (vm.thread.turns.getOrNull(index) === turn) {
                    val sources = if (turn.excerpt.isEmpty()) emptyList() else books.sources() + localSources(notes, vm.thread.project.isEmpty())
                    vm.revisit(index, retry, sources)
                }
            }, enabled = ready) {
                Text(if (retry) "Retry" else "Edit question")
            } }, dismissButton = { TextButton({ prompt = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSheets(vm: ChatModel, books: LibraryModel) {
    LaunchedEffect(vm.recent) { if (!vm.recent) vm.organizeEdit = null }
    if (!vm.temporary) vm.stopped?.let { StopChoice(vm, it) }
    if (!vm.temporary) vm.unsaved?.let { UnsavedReplyChoice(vm, it) }
    if (!vm.temporary && !vm.reviewing && vm.recent) ModalBottomSheet(onDismissRequest = { vm.models = null; vm.recent = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 28.dp)) {
            History(vm, books)
        }
    }
    MeteredQuestion(vm)
    vm.error?.let { AlertDialog(onDismissRequest = { vm.error = null }, text = { Text(it) },
        confirmButton = { TextButton(onClick = { vm.error = null }) { Text("OK") } }) }
}

// Downloads start from Models, Offline setup, Home and the first question. One answer covers the batch.
@Composable
private fun MeteredQuestion(vm: ChatModel) {
    val ask = vm.meteredAsk ?: return
    AlertDialog(onDismissRequest = vm::cancelMetered, title = { Text("Mobile data") },
        text = { Text("This connection is metered, so it may cost money. ${megabyteLabel(ask.bytes)} still to download.") },
        confirmButton = { TextButton(onClick = vm::allowMetered) { Text("Download anyway") } },
        dismissButton = { TextButton(onClick = vm::cancelMetered) { Text("Cancel") } })
}

@Composable
private fun DiscardChatWork(title: String, action: String, cancel: () -> Unit, discard: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) },
        text = { Text("Your unsent message and any attachment will be discarded.") },
        confirmButton = { TextButton({ cancel(); discard() }) { Text(action) } },
        dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable
private fun History(vm: ChatModel, books: LibraryModel) {
    var project by remember { mutableStateOf<String?>(null) }
    val projects = remember(vm.history) { vm.history.projects() }
    val selected = project?.takeIf { it in projects }
    val logs = remember(vm.history, selected) { vm.history.inProject(selected).pinnedFirst() }
    vm.organizeEdit?.let { edit ->
        OrganizeChat(vm, edit, projects, { vm.organizeEdit = null }) { folder ->
            if (selected != null) project = folder.ifEmpty { null }
            vm.organizeEdit = null
        }
    }
    val work = vm.work
    var remove by remember(work) { mutableStateOf<ThreadLog?>(null) }
    var query by remember { mutableStateOf("") }
    var replacement by remember(work) { mutableStateOf<Pair<ThreadLog, Int?>?>(null) }
    fun choose(log: ThreadLog, index: Int?) {
        if (work.occupied) replacement = log to index
        else vm.open(log, index)
    }
    replacement?.let { (log, index) ->
        DiscardChatWork("Open this chat?", "Discard and open", { replacement = null }) {
            if (log in vm.history) vm.open(log, index, discard = work)
        }
    }
    Text("Chat history", style = MaterialTheme.typography.headlineSmall)
    ChatShelfNotes(vm)
    if (vm.history.isEmpty()) {
        Text("Conversations appear here after the first reply.", Modifier.padding(vertical = 18.dp), color = Quiet)
    } else {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 14.dp),
            singleLine = true, placeholder = { Text("Search chats and sources") },
            leadingIcon = { Glyph(Mark.Search, Quiet, 20) },
            trailingIcon = { if (query.isNotEmpty()) Action(Mark.Close, "Clear search") { query = "" } },
            shape = TopoShape, colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule))
        if (vm.olderChats.isNotEmpty()) Text("Search covers the chats listed.", color = Quiet, fontSize = 13.sp)
        if (projects.isNotEmpty()) ProjectFilter(projects, selected) { project = it }
        if (query.isBlank()) {
            if (selected != null) key(selected) {
                Row {
                    TextButton({ vm.recent = false; vm.showMemory(MemoryPanel(selected)) }, enabled = !vm.organizing) {
                        Text("Review memory")
                    }
                    Column(Modifier.weight(1f)) { ProjectExportAction(vm, books, selected) }
                }
            }
            LazyColumn { items(logs, key = { it.id }) { log ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { choose(log, null) }.heightIn(min = 48.dp).padding(vertical = 8.dp)) {
                        val tags = listOfNotNull("Pinned".takeIf { log.pinned }, log.project.takeIf { it.isNotEmpty() })
                        if (tags.isNotEmpty()) Text(tags.joinToString("  ·  "), color = Violet, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(log.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Action(Mark.Compose, "Organize chat", !vm.organizing) { vm.organizeEdit = OrganizeEdit(log) }
                    Action(Mark.Close, "Delete chat", !vm.organizing) { remove = log }
                }
            }
            if (vm.olderChats.isNotEmpty()) item { OlderChatsRow(vm) }
            }
        } else key(query, logs) {
            HistoryMatches(logs, query) { choose(it.log, it.index) }
        }
    }
    remove?.let { log ->
        if (work.losesOnDelete(log.id)) {
            DiscardChatWork("Delete the current chat?", "Discard and delete", { remove = null }) {
                vm.forget(log, work)
            }
        } else AlertDialog(onDismissRequest = { remove = null }, title = { Text("Delete chat?") },
            confirmButton = { TextButton(onClick = { vm.forget(log, work); remove = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } })
    }
}

@Composable
private fun HistoryMatches(logs: List<ThreadLog>, query: String, open: (HistoryHit) -> Unit) {
    var limit by remember { mutableIntStateOf(40) }
    val hits by produceState<List<HistoryHit>?>(null, limit) {
        val count = limit
        delay(140)
        value = withContext(Dispatchers.Default) {
            searchTurns(logs, query) { ensureActive() }.take(count + 1).toList()
        }
    }
    val results = hits
    when {
        results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        results.isEmpty() -> Text("No matching messages or sources", color = Quiet, modifier = Modifier.padding(vertical = 16.dp))
        else -> LazyColumn {
            items(minOf(limit, results.size)) { i ->
                val hit = results[i]
                Column(Modifier.fillMaxWidth().clickable { open(hit) }.padding(vertical = 14.dp)) {
                    Text("${hit.field}  ·  Turn ${hit.index + 1}  ·  ${hit.log.turns[hit.index].model}",
                        color = Violet, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(hit.preview, Modifier.padding(top = 4.dp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (hit.index != 0 || hit.field != "Question") Text(hit.log.label,
                        color = Quiet, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = Rule)
            }
            if (results.size > limit) item { TextButton({ limit += 40 }) { Text("Show more matches") } }
        }
    }
}
