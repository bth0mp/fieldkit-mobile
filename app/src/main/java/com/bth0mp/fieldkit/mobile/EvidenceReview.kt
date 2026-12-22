package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File

@Composable
internal fun PassageCards(turn: Turn, tray: PassageComparison? = null, open: ((Int) -> Unit)? = null) {
    val citations = remember(turn) { turn.citations() }
    if (turn.partialSearch) Text("Partial search · checked only part of the question or material, or results limited.", color = Violet)
    Text(turn.reference, color = Violet, style = TopoMeta)
    val review = remember(turn) { turn.review() }
    review.stop?.let { Text(it, color = Violet) }
    if (citations.isEmpty()) {
        Text("Saved text only. No verifiable passage boundaries.", color = Quiet)
        SelectionContainer { Text(turn.excerpt) }
        return
    }
    if (review.missing.isNotEmpty()) Text("Question words not found in the selected material: ${review.missing.joinToString()}. Check other wording.")
    if (review.conflicts.isNotEmpty()) Text("Possible conflicts · compare values, units and context:\n${review.conflicts.joinToString("\n")}")
    else if (citations.size > 1) Text("Read separately. Different editions may disagree even when numbers match.", color = Quiet)
    citations.forEachIndexed { i, citation ->
        val link = citation.link
        val where = when {
            link.pdfPage != null -> "page ${link.pdfPage}"
            link.edition.isNotEmpty() -> "article ${link.cluster}:${link.blob}"
            else -> "character ${link.start + 1}"
        }
        val label = "[${i + 1}] $where · ${link.edition.ifEmpty { link.digest }.take(10)}"
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Rule)
        Text("Verbatim $label", Modifier.padding(bottom = 8.dp), color = Violet, style = TopoMeta)
        Surface(color = Panel, shape = TopoShape, border = BorderStroke(1.dp, Rule)) {
            SelectionContainer { Text(citation.saved, Modifier.fillMaxWidth().padding(12.dp)) }
        }
        if (open != null) OutlinedButton({ open(i) }, Modifier.fillMaxWidth()) { Text("Open original [${i + 1}]") }
        if (tray != null) {
            val title = if (citations.size == 1) turn.reference else turn.reference.lines().getOrNull(i) ?: label
            AddToComparison(tray, Passage(title, citation.saved, links = listOf(link), partialSearch = turn.partialSearch))
        }
    }
}

internal suspend fun Turn.checkedSources(context: android.content.Context, project: String,
                                         sources: List<ShelfSource>): Passage? = originalRead.withLock {
    withContext(Dispatchers.IO) {
        val root = context.noBackupFilesDir
        val store = project.takeIf { it.isNotEmpty() }?.let { ProjectSources(root, it) }
        val selection = store?.load()
        // A project searches only its chosen files, and scans cannot be among them.
        val scans = if (project.isEmpty()) context.scanStore().cited(links) else emptyList()
        val packet = verifyReuse(project, selection, sources + scans) { citation ->
            citation.openPdf(PdfShelf(File(root, "pdf-v1")).books()) { book, page ->
                requestPdf(context, book, page)
            }.original
        }
        // A slow provider may have held the reader while the selection changed.
        packet?.takeIf { store?.load() == selection }
    }
}

@Composable
internal fun FollowUp(vm: ChatModel, index: Int, turn: Turn, books: LibraryModel, notes: List<Note>?,
                      cancel: () -> Unit, done: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val log = vm.thread
    val work = vm.work
    val sources = remember(books.files, books.linked, notes, log.project) {
        books.sources() + localSources(notes, log.project.isEmpty())
    }
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val guard = remember { FollowUpPreview(log, index, turn, work) }
    val eligible = guard.current(log, work) && !vm.busy && !vm.organizing
    val preview = remember(turn, work.draft) { turn.copy(question = work.draft) }
    val plan = vm.active?.plan(vm.options, vm.activePreset, vm.rules, log, vm.saver, work.draft,
        Passage(turn.reference, turn.excerpt, turn.sourceCount, turn.links, turn.partialSearch))
    fun dismiss() { guard.cancel(); cancel() }
    AlertDialog(onDismissRequest = ::dismiss, containerColor = Panel, title = { Text("Use these sources again?") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Only this draft · ${log.project.ifEmpty { "No project" }}. Originals will be checked before attaching. Nothing is sent.")
            Text(work.draft.ifBlank { "Type your follow-up in Chats after attaching." })
            Text("${turn.excerpt.length}/950 characters including source numbers. Budget changes as you type.")
            if (plan != null) Text("${plan.inputBytes} input bytes estimated · ${plan.memoryLabel} · ${plan.outputLabel}")
            else Text("No model chosen. Check Reply settings for the final context budget.")
            if (!eligible) Text("Finish the current action or detach the existing source first.")
            noteSourcesNotice(notes, log.project.isEmpty())?.let { Text(it, color = Violet) }
            if (message.isNotEmpty()) Text(message, color = Violet)
            PassageCards(preview)
        }
    }, dismissButton = { TextButton(::dismiss) { Text("Cancel") } }, confirmButton = {
        Button(enabled = eligible && !checking, onClick = {
            checking = true
            message = ""
            scope.launch {
                try {
                    val packet = turn.checkedSources(context, log.project, sources)
                    ensureActive()
                    if (packet == null) message = "Original changed, unavailable or outside this project. Open each original to check. Nothing attached."
                    else if (vm.temporary || vm.reviewing || !guard.current(vm.thread, vm.work) || vm.busy || vm.organizing)
                        message = "Draft changed. Nothing attached."
                    else {
                        vm.source = packet
                        done()
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Couldn’t check the files. Nothing attached." }
                catch (_: OutOfMemoryError) { message = "Not enough memory to check the files. Nothing attached." }
                finally { checking = false }
            }
        }) { Text(if (checking) "Checking…" else "Check and attach") }
    })
}
