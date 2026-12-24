package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Closing the reader cancels delivery, but a provider or decompressor could still be busy.
internal val originalRead = Mutex()

// `notesApply` is false where notes are never among the sources: in a project chat and in Ask project files.
// The line about a closed notebook is then left out.
@Composable
internal fun SourceDialog(turn: Turn, books: LibraryModel, notes: List<Note>?, notesApply: Boolean,
                          vm: ChatModel? = null, index: Int = -1, initial: Int = -1, close: () -> Unit) {
    val citations = remember(turn) { turn.citations() }
    var selected by remember(turn) { mutableIntStateOf(initial) }
    var reuse by remember(turn) { mutableStateOf(false) }
    if (reuse && vm != null) {
        key(books.files, books.linked, notes, vm.thread.id, vm.thread.project) {
            FollowUp(vm, index, turn, books, notes, { reuse = false }, close)
        }
        return
    }
    val citation = citations.getOrNull(selected)
    val check = remember(turn) { turn.claimCheck() }
    var comparing by remember(turn) { mutableStateOf(false) }
    fun back() {
        when {
            initial >= 0 -> close()
            citation != null -> selected = -1
            comparing -> comparing = false
            else -> close()
        }
    }
    AlertDialog(onDismissRequest = ::back, containerColor = Panel,
        title = { Text(when {
            citation != null -> "Original [${selected + 1}]"
            comparing -> "Compare answer"
            else -> "Saved evidence"
        }) },
        text = {
            if (comparing && check != null) AnswerComparison(check, turn)
            else if (citation == null) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (check != null) {
                        OutlinedButton({ comparing = true }, Modifier.fillMaxWidth()) { Text("Compare answer") }
                        if (check.missingWords.isNotEmpty()) Text("Question words not found in saved text: ${check.missingWords.joinToString()}. Check for other wording or missing evidence.")
                        val uncited = check.parts.count { it.cited.isEmpty() }
                        val invalid = check.parts.count { it.badMarker }
                        val missing = check.parts.count { it.absent.isNotEmpty() }
                        val partial = check.parts.count { it.hasPartial }
                        if (uncited + invalid + missing + partial > 0) Text("Answer parts: $uncited without a valid citation · " +
                            "$invalid with unclear brackets · $missing with numbers not found in cited text · " +
                            "$partial with numbers found in only some cited passages")
                    } else if (!turn.passagesOnly) Text("Compare manually. Answer or passage boundaries exceed comparison limits.", color = Quiet)
                    if (vm != null && citations.isNotEmpty()) {
                        if (turn.evidenceScope == fingerprint(vm.thread.project)) {
                            Button({ reuse = true }, Modifier.fillMaxWidth()) { Text("Use these sources again") }
                        } else Text("Original project unknown or changed. Search again to attach.")
                    }
                    Text(turn.question)
                    if (!turn.passagesOnly) {
                        Text("${turn.answerLabel} · unverified model commentary · citation numbers aren’t proof", color = Violet)
                        SelectionContainer { Text(turn.answer) }
                    }
                    PassageCards(turn, if (vm != null && vm.thread.project.isEmpty() && turn.evidenceScope == fingerprint("")) books.comparison else null) { selected = it }
                }
            } else if (citation.link.pdfPage != null) key(citation) {
                PdfOriginal(citation, citation.link.pdfPage)
            } else key(citation, books.files, books.linked, notes) {
                val sources = remember { books.sources() + localSources(notes, true) }
                Column {
                    noteSourcesNotice(notes, notesApply)?.let { Text(it, color = Quiet) }
                    ScanOriginal(citation) {
                        val canSave = vm != null && !vm.busy && !vm.organizing && vm.thread in vm.history &&
                            turn.evidenceScope == fingerprint(vm.thread.project)
                        LibraryOriginal(citation, sources, if (!canSave) null else { choice ->
                            vm?.rememberLocation(index, turn, selected, choice)
                            close()
                        })
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = if (initial >= 0) close else ::back) {
            Text(if (initial >= 0 || citation == null && !comparing) "Close" else "Back to saved text")
        } })
}

private class ArchiveAttempt(val source: ShelfSource, val label: String)

@Composable
private fun LibraryOriginal(citation: Citation, sources: List<ShelfSource>, save: ((ShelfSource) -> Unit)?) {
    val archives = remember(sources) { sources.filter { citation.at(it) != null } }
    var attempt by remember { mutableStateOf<ArchiveAttempt?>(null) }
    val chosen = attempt
    // Each tap gets fresh state, including a second try of the same provider.
    key(chosen) {
        val result by produceState<Original?>(null) {
            value = originalRead.withLock {
                withContext(Dispatchers.IO) {
                    if (chosen == null) citation.open(sources) { ensureActive() }
                    else citation.at(chosen.source)?.open(sources) { ensureActive() } ?: Original.Unavailable
                }
            }
        }
        when (val current = result) {
            null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            is Original.Found -> Column {
                if (chosen != null) {
                    Text("Matched · ${chosen.label}", maxLines = 2)
                    if (save != null) OutlinedButton({ save(chosen.source) }) { Text("Remember this location for this excerpt") }
                    TextButton({ attempt = null }) { Text("Back without changing link") }
                } else sources.singleOrNull { it.projectKey == citation.link.key }?.let { Text(it.name, maxLines = 2) }
                OriginalReader(current)
            }
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    if (chosen != null) Text("Checked · ${chosen.label}", maxLines = 2)
                    Text(when {
                        current == Original.Unavailable -> "Source unavailable. Check Library, file access or memory."
                        chosen != null -> "This file doesn’t match the saved source."
                        else -> "Source changed. The original no longer matches."
                    })
                }
                item { Text("Moved file? Add the same edition in Library. For a project, select the new location in Project files first. Checking alone does not change the saved link.") }
                item { Text("Saved excerpt", color = Violet) }
                item { SelectionContainer { Text(citation.saved) } }
                if (archives.isNotEmpty()) {
                    item { Text("Check a Library file", color = Violet) }
                    itemsIndexed(archives) { index, archive ->
                        val kind = if (archive.identity.startsWith("link:")) "Linked" else "Private copy"
                        val label = "${index + 1} · $kind · ${archive.name.take(120)}"
                        OutlinedButton({ attempt = ArchiveAttempt(archive, label) }, Modifier.fillMaxWidth()) {
                            Text("Check $label", maxLines = 3)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfOriginal(citation: Citation, number: Int) {
    val context = LocalContext.current.applicationContext
    val result by produceState<PdfReturn?>(null) {
        value = originalRead.withLock {
            withContext(Dispatchers.IO) {
                try {
                    val shelf = PdfShelf(File(context.noBackupFilesDir, "pdf-v1"))
                    citation.openPdf(shelf.books()) { book, page -> requestPdf(context, book, page) }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { PdfReturn(Original.Unavailable) }
                catch (_: OutOfMemoryError) { PdfReturn(Original.Unavailable) }
            }
        }
    }
    val current = result
    if (current == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    var layout by remember { mutableStateOf(false) }
    val image = current.page?.image
    val source = current.original
    if (source is Original.Found && image != null) {
        Column {
            OutlinedButton({ layout = !layout }) {
                Text(if (layout) "Show highlighted text" else "Show page $number layout")
            }
            if (layout) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Image(image.asImageBitmap(), "PDF page $number", Modifier.heightIn(max = 3000.dp).fillMaxWidth()
                        .aspectRatio(image.width.toFloat() / image.height))
                }
            } else OriginalReader(source)
        }
    } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (source == Original.Changed) "Page $number changed or renders differently."
            else "Page $number unavailable. Check the private PDF copy and available memory.")
        Text("Saved excerpt", color = Violet)
        SelectionContainer { Text(citation.saved) }
    }
}

@Composable
private fun AnswerComparison(check: ClaimCheck, turn: Turn) {
    var index by remember(check) { mutableIntStateOf(0) }
    val part = check.parts[index]
    key(index) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (turn.partialSearch) Text("Partial search · question or results limited", color = Violet)
            Text("${turn.answerLabel} part ${index + 1} of ${check.parts.size}", color = Violet)
            if (check.parts.size > 1) Row(Modifier.fillMaxWidth()) {
                TextButton({ index = (index - 1).coerceAtLeast(0) }, Modifier.weight(1f), enabled = index > 0) { Text("Previous") }
                TextButton({ index = (index + 1).coerceAtMost(check.parts.lastIndex) }, Modifier.weight(1f), enabled = index < check.parts.lastIndex) { Text("Next") }
            }
            Text("Unverified model commentary · citation numbers aren’t proof", color = Violet)
            SelectionContainer { Text(part.text) }
            if (part.badMarker) Text("Unclear brackets or unavailable source number. Check the reference.")
            if (part.sameWording.isNotEmpty()) Text("No citation in this part, but its main words are in one sentence of " +
                "${part.sameWording.joinToString { "[$it]" }}. Read that sentence below to confirm.")
            else if (part.cited.isEmpty()) Text("No valid citation in this part. Don’t assume it came from the library.")
            if (part.absent.isNotEmpty()) Text("Not found in any cited passage: ${part.absent.joinToString()}")
            Text("Split by punctuation and line breaks. Only literal numbers are compared. Check units, meaning and possible disagreements yourself.", color = Quiet)
            var focus by remember(part) { mutableIntStateOf(0) }
            val match = part.matches.getOrNull(focus)
            if (match != null) {
                val sources = match.locations.keys.joinToString { "[$it]" }
                val where = if (match.locations.size < part.cited.size) "Only some cited passages" else "Cited passages"
                Text("Matched number ${focus + 1} of ${part.matches.size}: ${match.value}", color = Violet)
                Text("$where contain ${match.value}: $sources")
                if (part.matches.size > 1) Row(Modifier.fillMaxWidth()) {
                    TextButton({ focus = (focus - 1).coerceAtLeast(0) }, Modifier.weight(1f), enabled = focus > 0) {
                        Text("Previous number")
                    }
                    TextButton({ focus = (focus + 1).coerceAtMost(part.matches.lastIndex) }, Modifier.weight(1f),
                        enabled = focus < part.matches.lastIndex) { Text("Next number") }
                }
            }
            check.passages.forEachIndexed { i, passage ->
                val number = i + 1
                HorizontalDivider(color = Rule)
                Text(if (number in part.cited) "[$number] Cited here" else "[$number] Not cited here", color = Violet)
                val missing = part.missingFrom(number)
                if (missing.isNotEmpty()) Text("Numbers absent here: ${missing.joinToString()}")
                val highlighted = remember(match, passage, number) {
                    buildAnnotatedString {
                        append(passage)
                        match?.locations?.get(number)?.forEach { range ->
                            addStyle(SpanStyle(color = Ink, background = Violet), range.first, range.last + 1)
                        }
                    }
                }
                SelectionContainer { Text(highlighted) }
            }
        }
    }
}

@Composable
private fun OriginalReader(source: Original.Found) {
    val ranges = remember(source) { source.body.readerRanges(source.highlight) }
    val focus = ranges.indexOfFirst { it.first == source.highlight.first }
    val list = rememberLazyListState(focus)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Matching text · from character ${source.highlight.first + 1}", color = Violet)
        LazyColumn(state = list) {
            itemsIndexed(ranges) { i, range ->
                val text = buildAnnotatedString {
                    append(source.body.substring(range))
                    if (i == focus) addStyle(SpanStyle(color = Ink, background = Violet), 0, source.highlight.last - range.first + 1)
                }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}
