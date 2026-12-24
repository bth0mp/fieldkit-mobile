package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.io.File
import kotlinx.coroutines.*

@Composable
internal fun Find(value: String, label: String, focus: Boolean = false, set: (String) -> Unit) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(focus) { if (focus) requester.requestFocus() }
    OutlinedTextField(value, set, Modifier.focusRequester(requester).fillMaxWidth().padding(bottom = 12.dp), singleLine = true,
        placeholder = { Text(label) }, leadingIcon = { Glyph(Mark.Search, Quiet, 20) },
        shape = TopoShape, colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule, unfocusedContainerColor = Panel))
}

@Composable
private fun Bookmark(vm: LibraryModel, item: Passage) {
    if (!vm.attaching) AddToComparison(vm.comparison, item)
    val saved = vm.saved
    when {
        item.body.isBlank() -> return
        saved == null -> Text("Saved passages unavailable")
        saved.any { it.body == item.body } -> Text("Saved in Library", color = Violet)
        saved.size >= COPY_LIMIT -> Text("Saved passages full. Delete a copy in Library first.")
        else -> TextButton({ vm.bookmark(item) }, enabled = !vm.busy) {
            Text("Save private copy · stays after source removal")
        }
    }
}

@Composable
private fun ColumnScope.GuideResults(vm: LibraryModel, guide: Passage, term: String, label: String, enabled: Boolean, ask: (Passage) -> Unit) {
    val limit = if (vm.fullGuide) FIND_LIMIT else 950
    if (term.length > limit) {
        Text("Use $limit characters or fewer.")
        return
    }
    val hits = produceState<GuideHits?>(null) {
        delay(180)
        value = withContext(Dispatchers.Default) { findInText(guide, term, limit) { ensureActive() } }
    }.value
    if (hits == null || hits.count == 0) {
        Text(if (hits == null) "Finding…" else "No matches.", color = Quiet)
        return
    }
    var index by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    if (hits.limited) Text("First ${hits.count} matches only. Refine the search for later text.", color = Quiet)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton({ index = (index + hits.count - 1) % hits.count }) { Text("Previous") }
        Text("${index + 1} of ${hits.count}" + if (hits.limited) "+" else "")
        TextButton({ index = (index + 1) % hits.count }) { Text("Next") }
    }
    key(index) {
        val match = remember { hits.at(index) }
        val scroll = remember { ScrollState(0) }
        var top by remember { mutableIntStateOf(-1) }
        LaunchedEffect(top) { if (top >= 0) scroll.scrollTo(top) }
        Column(Modifier.weight(1f).verticalScroll(scroll)) {
            val colors = MaterialTheme.colorScheme
            val mark = SpanStyle(color = colors.onPrimary, background = colors.primary)
            SelectionContainer {
                Text(AnnotatedString(match.passage.body, listOf(AnnotatedString.Range(mark, match.highlight.first, match.highlight.last + 1))),
                    style = MaterialTheme.typography.bodyLarge, onTextLayout = {
                        top = it.getLineTop(it.getLineForOffset(match.highlight.first)).toInt()
                    })
            }
            TextButton({ ask(match.passage) }, enabled = enabled) { Text(label) }
            Bookmark(vm, match.passage)
        }
    }
}

private class LocalFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: android.net.Uri?): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class LocalGuides : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
private fun ArticleLinks(vm: LibraryModel, page: ArticlePage, rememberPlace: () -> Unit) {
    if (page.targets.isEmpty()) return
    if (page.depth >= 4) {
        Text("Back for more links", color = Quiet, fontSize = 12.sp, modifier = Modifier.widthIn(max = 100.dp))
        return
    }
    var show by remember { mutableStateOf(false) }
    TextButton({ rememberPlace(); show = true }, enabled = !vm.busy) { Text("Links") }
    if (!show) return
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    fun dismiss() { job?.cancel(); show = false }
    AlertDialog(onDismissRequest = ::dismiss, title = { Text("Links in this archive") }, text = {
        Column {
            if (job != null) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(if (failed) "Can’t open this link. The article may be missing, changed or unsupported."
                else "Up to 40 local paths. Availability checked on tap.", color = if (failed) Violet else Quiet)
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(page.targets.toList()) { target ->
                    TextButton(onClick = {
                        if (job == null) {
                            failed = false
                            job = scope.launch {
                                try { vm.follow(page, target) }
                                catch (e: CancellationException) { throw e }
                                catch (_: OutOfMemoryError) { failed = true }
                                catch (_: Exception) { failed = true }
                                finally { job = null }
                            }
                        }
                    }, enabled = job == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(target.substring(2), Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }, confirmButton = { TextButton(::dismiss) { Text(if (job == null) "Close" else "Cancel") } })
}

@Composable
private fun LinkRow(vm: LibraryModel, link: LinkedBook, unlink: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.open(link) }, verticalAlignment = Alignment.CenterVertically) {
        Glyph(Mark.Book, Violet)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(link.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val code = remember(link.uri) { fingerprint("link:${link.uri}").take(8) }
            Text("${link.folder ?: "Linked file"} · $code", color = Violet, fontSize = 13.sp)
            link.reason?.let { Text(it, color = Violet, fontSize = 13.sp) }
        }
        if (link.folder == null) Action(Mark.Close, "Unlink ${link.name}", !vm.busy) { unlink() }
    }
    HorizontalDivider(color = Rule)
}

@Composable
fun ColumnScope.LibraryScreen(vm: LibraryModel, notes: List<Note>?, chat: ChatModel) {
    var pdf by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var getting by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var guideQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var guideCategory by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val guidePlace = rememberLazyListState()
    fun attachToChat(excerpt: Passage): String? {
        if (chat.reviewing || chat.temporary) return "Finish the chat preview or end temporary chat first."
        if (chat.thread.project.isNotBlank()) return "Use Project files in Chats to search this project, or start a new chat first."
        if (chat.source != null || chat.organizing || chat.busy) return "Finish the current action or detach the existing passage in Chats first."
        chat.source = excerpt
        chat.recent = false
        vm.page = Page.Chats
        return null
    }
    val scans = vm.scans
    LaunchedEffect(pdf, scans.visible) { if (!pdf && !scans.visible) scans.refresh() }
    if (scans.visible && (!vm.attaching || scans.opened != null)) {
        ScanScreen(scans, vm.attaching) { passage ->
            val failure = if (vm.attaching) {
                vm.home.attach(passage)
                vm.attaching = false
                vm.page = Page.Home
                null
            } else attachToChat(passage)
            if (failure == null) { scans.visible = false; scans.opened = null }
            failure
        }
        return
    }
    if (!vm.attaching) ComparisonBar(vm.comparison, ::attachToChat)
    if (pdf && !vm.attaching) {
        PdfReader(vm.pdf, vm.comparison, ::attachToChat, vm.pdfText, backCloses = getting || vm.passage != null) { pdf = false }
        return
    }
    if (getting && !vm.attaching) {
        GuideShelf(vm.downloads, guideQuery, { guideQuery = it }, guideCategory, { guideCategory = it }, guidePlace,
            { vm.pdf.open(it); pdf = true }) { getting = false }
        return
    }
    val packPicker = rememberLauncherForActivityResult(remember { LocalGuides() }, vm::reviewGuides)
    vm.guidePack?.let { GuidePackDialog(it, vm.busy, vm::dismissGuides, vm::importGuides) }
    val picker = rememberLauncherForActivityResult(remember { LocalOpen() }) { it?.let(vm::addFile) }
    val linker = rememberLauncherForActivityResult(remember { LocalFolder() }) { it?.let(vm::linkFolder) }
    var detach by remember { mutableStateOf<ZimFolder?>(null) }
    var unlink by remember { mutableStateOf<LinkedBook?>(null) }
    var help by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<ResourcePage?>(null) }
    val current = vm.passage
    val archive = vm.archive
    var remove by remember { mutableStateOf<File?>(null) }
    BackHandler(current != null || archive != null) { if (!vm.busy) vm.close() }
    if (vm.attaching) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Choose a passage for Home", Modifier.weight(1f), color = Violet, fontSize = 15.sp)
            TextButton({ vm.attaching = false; vm.page = Page.Home }) { Text("Cancel") }
        }
    }
    if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    vm.copying?.let { copy ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(importProgressText(copy.copied, copy.total), Modifier.weight(1f), color = Quiet, fontSize = 13.sp)
            TextButton(vm::cancelImport) { Text("Cancel") }
        }
    }
    vm.error?.let { AlertDialog(onDismissRequest = { vm.error = null }, text = { Text(it) }, confirmButton = {
        TextButton(onClick = { vm.error = null }) { Text("OK") }
    }) }
    val article = vm.reading
    val articleList = article?.let {
        androidx.compose.runtime.saveable.rememberSaveable(it, saver = LazyListState.Saver) { LazyListState(it.row, it.offset) }
    }
    // Another tab, such as Chats after Ask, removes the reader from the screen.
    if (article != null && articleList != null) DisposableEffect(articleList) {
        onDispose {
            article.row = articleList.firstVisibleItemIndex
            article.offset = articleList.firstVisibleItemScrollOffset
        }
    }
    val guideList = if (current == null || article != null) null
        else remember(current) { LazyListState(vm.guideRow, vm.guideOffset) }
    if (guideList != null) DisposableEffect(guideList) {
        onDispose {
            // Another guide may already be open. It starts at the top.
            if (vm.passage === current) {
                vm.guideRow = guideList.firstVisibleItemIndex
                vm.guideOffset = guideList.firstVisibleItemScrollOffset
            }
        }
    }
    var term by androidx.compose.runtime.saveable.rememberSaveable(article, current) { mutableStateOf(article?.filter.orEmpty()) }
    if (current != null || archive != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Action(Mark.Back, "Back", !vm.busy) { vm.close() }
            Text(current?.title ?: vm.book.orEmpty(), Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (article != null && articleList != null) key(article) {
                ArticleLinks(vm, article) {
                    article.filter = term
                    article.row = articleList.firstVisibleItemIndex
                    article.offset = articleList.firstVisibleItemScrollOffset
                }
            }
        }
    }
    if (current != null) {
        Find(term, if (vm.fullGuide) "Find in guide" else "Find in text") {
            if (it.length <= 950) {
                term = it
                article?.filter = it
            }
        }
        val ask: (Passage) -> Unit = { excerpt ->
            if (vm.attaching) {
                vm.home.attach(excerpt)
                vm.attaching = false
                vm.page = Page.Home
            } else vm.error = attachToChat(excerpt)
        }
        val label = if (vm.attaching) "Attach passage" else "Ask about this passage"
        val enabled = vm.attaching || !chat.busy
        if (term.isNotBlank()) {
            key(current, term) { GuideResults(vm, current, term, label, enabled, ask) }
            return
        }
        // The text of a PDF page leaves out its drawings and tables, so the page itself is one tap away.
        val page = current.links.singleOrNull()?.pdfPage
        val book = if (page == null || vm.attaching) null
            else vm.pdfText.states.keys.firstOrNull { it.sourceKey() == current.links.single().key }
        if (page != null && book != null) OutlinedButton({ vm.pdf.open(book, page); pdf = true }, Modifier.heightIn(min = 48.dp)) {
            Text("Show page $page")
        }
        val chunks = remember(current) { current.body.readerRanges() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = articleList ?: guideList ?: rememberLazyListState()) {
            items(chunks.size) { i ->
                val range = chunks[i]
                val item = current.slice("${current.title} · ${i+1}", range.first, range.last + 1)
                SelectionContainer { Text(item.body, style = MaterialTheme.typography.bodyLarge) }
                TextButton(enabled = enabled, onClick = { ask(item) }) { Text(label) }
                Bookmark(vm, item)
                HorizontalDivider(color = Rule)
            }
        }
    } else if (archive != null) {
        ArchiveSearch(vm, archive)
    } else {
        Heading("Library") { Action(Mark.Plus, "Add file", !vm.busy) { picker.launch(arrayOf("*/*")) } }
        val picks = vm.searchFiles
        val pdfs = vm.pdfText.sources
        val all = remember(vm.files, vm.linked, scans.entries, pdfs) { vm.sources() + scans.entries.map { it.source } + pdfs }
        val scope = remember(all, picks) { ShelfScope(all, picks) }
        val prompt = when {
            picks != null -> "Search selected files"
            vm.attaching -> "Search guides and files"
            else -> "Search guides, files and notes"
        }
        Find(vm.query, prompt, vm.focusSearch) {
            if (it.trim() != vm.query.trim()) vm.shelfPages.reset()
            vm.query = it
        }
        LaunchedEffect(Unit) { vm.focusSearch = false }
        var choosing by remember { mutableStateOf(false) }
        if (choosing) ShelfPicker(scope, picks, { choosing = false }) {
            vm.searchFiles = it
            choosing = false
        }
        val q = vm.query.trim()
        val sources = scope.sources
        val searching = q.isNotEmpty() && sources.isNotEmpty()
        val load = if (searching && q.length <= 950) shelfLoad(vm.shelfPages, sources, q) else null
        val result = load?.result
        val docs = vm.files.filter { scope.shows("copy:${it.name}", q) && it.name.contains(q, true) }
        val linked = vm.linked.filter { scope.shows("link:${it.uri}", q) && it.name.contains(q, true) }
        val count = if (vm.attaching || (!scope.includeNotes && q.isNotEmpty()) || notes == null) 0 else notes.count { it.text.contains(q, true) }
        var expanded by remember { mutableStateOf(false) }
        var deleting by remember { mutableStateOf<Passage?>(null) }
        deleting?.let { copy ->
            AlertDialog(onDismissRequest = { deleting = null }, title = { Text("Delete saved copy?") },
                text = { Column {
                    Text("The original and chat attachments won’t change.")
                    Text(copy.body, Modifier.verticalScroll(rememberScrollState()))
                } },
                confirmButton = { TextButton({ vm.deleteBookmark(copy); deleting = null }, enabled = !vm.busy) { Text("Delete") } },
                dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
        }
        var restarting by remember { mutableStateOf(false) }
        if (restarting) AlertDialog(onDismissRequest = { restarting = false }, title = { Text("Start a new list?") },
            text = { Text("The saved passages file cannot be read. It stays on this phone under another name, and its passages will not be shown.") },
            confirmButton = { TextButton({ vm.startNewSavedList(); restarting = false }, enabled = !vm.busy) { Text("Start a new list") } },
            dismissButton = { TextButton({ restarting = false }) { Text("Cancel") } })
        val saved = vm.saved
        val list = rememberLazyListState()
        LaunchedEffect(picks, q) { list.scrollToItem(0) }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (scans.indexWarning.isNotBlank()) item { Text(scans.indexWarning, color = Violet) }
            if (q.isEmpty() && !vm.attaching) item {
                OutlinedButton(scans::enter, Modifier.fillMaxWidth(), enabled = !vm.busy) {
                    Text("Scan or import · photos and PDF pages (${scans.entries.size})")
                }
            }
            if (all.isNotEmpty() || picks != null) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ choosing = true }, Modifier.weight(1f), enabled = !vm.busy) {
                        Text(if (picks == null) "Choose files · searching all" else "Selected files only (${picks.size})")
                    }
                    if (picks != null) TextButton({ vm.searchFiles = null }, enabled = !vm.busy) { Text("All files") }
                }
                if (scope.blocked) Text("Search paused. Check missing or duplicate files in your selection.", color = Violet)
                else if (picks != null) Text(sources.joinToString(limit = 3) { it.name }, color = Quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (q.isEmpty()) {
                item {
                    if (saved == null) {
                        Text("Saved passages unavailable")
                        if (vm.savedDamaged) TextButton({ restarting = true }, enabled = !vm.busy) { Text("Start a new list") }
                    } else {
                        TextButton({ expanded = !expanded }) {
                            Text(if (expanded) "Hide saved passages" else "Saved passages (${saved.size}/$COPY_LIMIT)")
                        }
                        if (expanded) Text("Private text copies stay here after removing a source. Tap a copy to read or ask.", color = Quiet)
                        if (vm.savedNotice.isNotEmpty()) Text(vm.savedNotice, color = Violet)
                    }
                }
                if (expanded) items(saved.orEmpty()) { copy ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(copy.body, Modifier.weight(1f).clickable(enabled = !vm.busy) { vm.openGuide(copy) }.padding(12.dp),
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        TextButton({ deleting = copy }, enabled = !vm.busy) { Text("Delete") }
                    }
                }
            }
            // Also when nothing else can be searched: "No matches" alone would hide that these were left out.
            if (q.isNotEmpty() && picks == null) unsearchedNotice(vm.pdfText.supported, vm.pdfText.unsearched)?.let { notice ->
                item { Text(notice, color = Violet, fontSize = 13.sp) }
            }
            if (searching) {
                item {
                    when {
                        q.length > 950 -> Text("Use 950 characters or fewer to search inside files.", color = Quiet)
                        load != null -> {
                            Text("Search covers approved scans, text, searchable PDFs, titles and indexed articles", color = Quiet, fontSize = 13.sp)
                            ShelfControls(load, !vm.busy)
                        }
                    }
                }
                if (result != null) {
                    items(result.hits) { hit ->
                        Column(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) {
                            val scan = scans.entries.firstOrNull { it.source.identity == hit.source.identity }
                            if (scan != null) scans.open(scan, q) else vm.open(hit)
                        }.padding(vertical = 8.dp)) {
                            Text(hit.label, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Text("${hit.book} · ${hit.source.shelfLabel}", color = Violet, fontSize = 13.sp)
                            hit.preview?.let { Text(it, color = Quiet, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                        }
                        val id = hit.source.identity
                        if (sources.size > 1 && scope.choices[id]?.size == 1) {
                            TextButton({ vm.searchFiles = setOf(id) }, enabled = !vm.busy) { Text("Only this file") }
                        }
                        HorizontalDivider(color = Rule)
                    }
                }
            }
            // Your own files come before the ways to add more. Archives of a linked folder stay under that folder.
            val (inFolder, single) = linked.partition { it.folder != null && q.isEmpty() }
            items(single) { link -> LinkRow(vm, link) { unlink = link } }
            items(docs) { file ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { vm.open(file) }, verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Mark.Book, Violet)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val code = remember(file) { fingerprint("copy:${file.name}").take(8) }
                        Text("Copy · $code", color = Violet, fontSize = 13.sp)
                    }
                    Action(Mark.Close, "Remove ${file.name}", !vm.busy) { remove = file }
                }
                HorizontalDivider(color = Rule)
            }
            if (q.isEmpty()) item {
                Surface(shape = TopoShape, color = Panel) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        if (!vm.attaching) {
                            Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { getting = true }
                                .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Glyph(Mark.Download, Violet)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text("Get guides", fontWeight = FontWeight.SemiBold)
                                    val running = vm.downloads.current
                                    Text(if (running == null) "${vm.downloads.guides.size} free guides to download · read offline"
                                        else "Downloading ${running.title} · " +
                                            transferStatus(vm.downloads.percent, vm.downloads.pausing),
                                        color = Quiet, fontSize = 13.sp)
                                }
                                Glyph(Mark.Next, Violet)
                            }
                            HorizontalDivider(color = Rule)
                        }
                        Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) {
                            help = ResourcePage.Guides
                        }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Mark.Book, Violet)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text("Guide resources", fontWeight = FontWeight.SemiBold)
                                Text("${guideSites.size} websites to browse yourself · Manuals, maps, health and more", color = Quiet, fontSize = 13.sp)
                            }
                            Glyph(Mark.Next, Violet)
                        }
                        if (!vm.attaching) {
                            HorizontalDivider(color = Rule)
                            Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) { pdf = true }
                                .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Glyph(Mark.Book, Violet)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    Text("PDF reader", fontWeight = FontWeight.SemiBold)
                                    Text(pdfTextStatus(vm.pdfText.supported, pdfs.size, vm.pdfText.states.size - pdfs.size - vm.pdfText.scans, vm.pdfText.scans,
                                        vm.pdfText.unread)
                                        ?: "Private copies · open by page", color = Quiet, fontSize = 13.sp)
                                }
                                Glyph(Mark.Next, Violet)
                            }
                        }
                        HorizontalDivider(color = Rule)
                        Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) {
                            packPicker.launch(arrayOf("text/*", "application/octet-stream"))
                        }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Mark.Library, Violet)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text("Import guide pack", fontWeight = FontWeight.SemiBold)
                                Text("Select up to 20 local .txt or .md files to search offline", color = Quiet, fontSize = 13.sp)
                            }
                            Glyph(Mark.Plus, Violet)
                        }
                        HorizontalDivider(color = Rule)
                        Row(Modifier.fillMaxWidth().clickable(enabled = !vm.busy) {
                            try { linker.launch(null) } catch (_: android.content.ActivityNotFoundException) {
                                vm.error = "No folder picker available. Use + to import a copy."
                            }
                        }
                            .padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(Mark.Book, Violet)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text("Link ZIM folder", fontWeight = FontWeight.SemiBold)
                                Text("Read .zim files in place, without copying them", color = Quiet, fontSize = 13.sp)
                            }
                            Glyph(Mark.Plus, Violet)
                        }
                        HorizontalDivider(color = Rule)
                        TextButton({ help = ResourcePage.Kiwix }, Modifier.fillMaxWidth()) { Text("Get ZIM files") }
                    }
                }
            }
            if (q.isEmpty() && vm.folders.isNotEmpty()) {
                item { Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("ZIM folders", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextButton(vm::refreshFolders, enabled = !vm.busy) { Text("Refresh") }
                } }
                items(vm.folders) { folder ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(folder.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val message = when {
                                folder.unavailable -> "Unavailable · reconnect storage or link this folder again"
                                folder.truncated -> "First 256 archives shown · split into smaller folders"
                                folder.books.isEmpty() -> "Add .zim files directly here, then refresh"
                                else -> "${folder.books.size} ZIM files · refresh after changes"
                            }
                            Text(message, color = Quiet, fontSize = 13.sp)
                        }
                        Action(Mark.Close, "Unlink folder ${folder.name}", !vm.busy) { detach = folder }
                    }
                }
            }
            items(inFolder) { link -> LinkRow(vm, link) { unlink = link } }
            if (!vm.attaching && (q.isEmpty() || count > 0 || notes == null)) item { ToolLink("Notes", notesToolHint(notes, count)) {
                vm.shortcutFrom = Page.Library
                vm.page = Page.Notes
            } }
            if (!scope.blocked && q.isNotEmpty() && count == 0 && docs.isEmpty() && linked.isEmpty() &&
                (!searching || (result != null && load.position.cursor == ShelfCursor() && !result.limited && result.hits.isEmpty()))) {
                item { Text("No matches in searchable titles, files or guides.", color = Quiet) }
            }
        }
    }
    help?.let { ResourceSheet(it) { help = null } }
    detach?.let { folder -> AlertDialog(onDismissRequest = { detach = null }, title = { Text("Unlink folder?") },
        text = { Text("Stop reading ${folder.name} and remove its search indexes? Your files will stay where they are.") },
        confirmButton = { TextButton({ vm.unlinkFolder(folder); detach = null }, enabled = !vm.busy) { Text("Unlink") } },
        dismissButton = { TextButton({ detach = null }) { Text("Cancel") } }) }
    unlink?.let { link -> AlertDialog(onDismissRequest = { unlink = null }, title = { Text("Remove link?") },
        text = { Text("${link.name} will stay in its original location. Its search index will be removed.") },
        confirmButton = { TextButton({ vm.unlink(link); unlink = null }) { Text("Unlink") } },
        dismissButton = { TextButton({ unlink = null }) { Text("Cancel") } }) }
    remove?.let { file -> AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove ${file.name}?") },
        text = { Text("Its search index will also be removed. The original file won’t change.") }, confirmButton = { TextButton(onClick = { vm.remove(file); remove = null }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } }) }
}
