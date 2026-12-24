package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.StatFs
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*

private object LocalPdf : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

// The group of pages that one Find tap searches, starting at the cursor. Null at the end of the document.
internal fun pdfGroup(cursor: Int, count: Int): IntRange? = if (cursor in 1..count) pdfRange(cursor, count) else null

// Zoom renders the page again at the scan edge. A larger render would hold more pixels than older phones
// can spare, and every pixel passes through the page service's pipe.
internal const val PDF_ZOOM_EDGE = SCAN_EDGE

internal fun pdfEdge(enlarged: Boolean) = if (enlarged) PDF_ZOOM_EDGE else PDF_EDGE

// Next needs the page count, which arrives with the first page that renders. On a failed page of a book whose
// length is still unknown it stays available, so a damaged first page does not block the pages after it.
internal fun pdfNextEnabled(number: Int, pages: Int, failed: Boolean): Boolean = if (pages > 0) number < pages else failed

internal enum class PdfAfterFailure { FitAgain, Unavailable }

// A failed zoom falls back to Fit once. A failed Fit render stays failed, so this cannot loop.
internal fun pdfAfterFailure(enlarged: Boolean): PdfAfterFailure = if (enlarged) PdfAfterFailure.FitAgain else PdfAfterFailure.Unavailable

// A reopened document is kept only while its copy is still on the shelf.
internal fun pdfStillOnShelf(open: PdfBook?, shelf: List<PdfBook>) = open == null || shelf.any { it.file == open.file }

internal class PdfFound(val pages: IntRange, val hits: List<PdfHit>)

// Private reader values that must survive rotation and page changes. LibraryModel holds one instance.
// Nothing here is written to storage.
internal class PdfReaderState(private val request: suspend (PdfBook, Int, String) -> PdfResult, private val scope: CoroutineScope) {
    constructor(app: Context, scope: CoroutineScope) : this({ book, number, text -> requestPdf(app, book, number, text) }, scope)

    var book by mutableStateOf<PdfBook?>(null)
        private set
    var query by mutableStateOf("")
        private set
    var cursor by mutableIntStateOf(1)
        private set
    var found by mutableStateOf<PdfFound?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    private var job by mutableStateOf<Job?>(null)
    val searching get() = job != null

    // The page to show first.
    var start = 1
        private set

    fun open(next: PdfBook?, page: Int = 1) {
        cancel()
        start = page
        book = next
        query = ""; cursor = 1; found = null; failed = false
    }

    fun setQuery(text: String, page: Int) {
        if (text == query) return
        cancel()
        query = text; cursor = page; found = null; failed = false
    }

    // The cursor moves on only when a group finishes, so a cancelled search repeats the same group.
    fun search(count: Int) {
        val target = book ?: return
        val group = pdfGroup(cursor, count) ?: return
        if (job != null) return
        val text = query.trim()
        failed = false
        // Started only after it is stored. A request that ends before its first pause would otherwise clear
        // `job` first and be stored afterwards, and Find would show as searching for ever.
        val next = scope.launch(start = CoroutineStart.LAZY) {
            val self = currentCoroutineContext().job
            try {
                val result = request(target, group.first, text)
                found = PdfFound(pdfRange(group.first, result.count), result.hits)
                cursor = group.last + 1
            } catch (_: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                failed = true
            }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            catch (_: OutOfMemoryError) { failed = true }
            finally { if (job === self) job = null }
        }
        job = next
        next.start()
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    fun restart() {
        cancel()
        cursor = 1; found = null; failed = false
    }
}

// backCloses: opened at one document from another page, so Back returns there and not to this reader's list.
@Composable
internal fun ColumnScope.PdfReader(state: PdfReaderState, comparison: PassageComparison, attach: (Passage) -> String?,
                                   text: PdfTextPrep, backCloses: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val root = remember { File(context.noBackupFilesDir, "pdf-v1") }
    val shelf = remember { PdfShelf(root) }
    var books by remember { mutableStateOf<List<PdfBook>?>(null) }
    var remove by remember { mutableStateOf<PdfBook?>(null) }
    var pending by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf("") }
    var work by remember { mutableStateOf<Job?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(LocalPdf) { uri ->
        if (uri != null && uri.scheme != "content") message = "Choose a local document."
        else pending = uri
    }
    LaunchedEffect(refresh) {
        try {
            val list = withContext(Dispatchers.IO) { shelf.books() }
            books = list
            if (!pdfStillOnShelf(state.book, list)) {
                state.open(null)
                message = "That private copy is no longer on this phone."
            }
        }
        catch (_: Exception) { ensureActive(); message = "Could not read private copies." }
    }
    fun back() {
        val wasOpen = state.book != null
        state.open(null)
        if (!wasOpen || backCloses) close()
    }
    BackHandler { back() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Action(Mark.Back, "Back") { back() }
        Text(state.book?.label ?: "PDF reader", style = MaterialTheme.typography.titleLarge, maxLines = 2)
    }
    val book = state.book
    if (book != null) {
        key(book) { PdfPages(state, book, comparison, attach) }
        return
    }
    fun change(action: suspend CoroutineScope.() -> Unit) {
        if (work != null) return
        message = ""
        work = scope.launch {
            try { withContext(Dispatchers.IO, action) }
            catch (_: CancellationException) { message = "Stopped. Check the list for any completed copy." }
            catch (_: Exception) { message = "Could not finish. Check access, storage, file type and size, then try again." }
            finally { work = null; refresh++; text.refresh() }
        }
    }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Up to $PDF_BOOKS private copies · 32 MiB each. Password-protected or damaged files may not open.", color = Quiet)
            PdfTextRow(text)
            if (message.isNotEmpty()) Text(message)
            if (work != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton({ work?.cancel() }) { Text("Cancel") }
            } else if (books == null) {
                TextButton({ refresh++ }) { Text("Refresh") }
            } else if (books.orEmpty().size < PDF_BOOKS) {
                Button({
                    try { picker.launch(arrayOf("application/pdf")) }
                    catch (_: Exception) { message = "File picker unavailable." }
                }) { Text("Choose local PDF") }
            } else Text("Remove a copy to make room.")
        }
        items(books.orEmpty(), key = { it.file.name }) { item ->
            Surface(color = Panel, shape = MaterialTheme.shapes.medium) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ state.open(item) }, Modifier.weight(1f), enabled = work == null) { Text(item.label) }
                    Action(Mark.Close, "Remove ${item.label}", work == null) { remove = item }
                }
            }
        }
    }
    remove?.let { target ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove private copy?") },
            text = { Text("${target.label}\nThe original file will not change. A downloaded guide can be downloaded again.") },
            dismissButton = { TextButton({ remove = null }) { Text("Cancel") } },
            confirmButton = { TextButton({ remove = null; change { shelf.remove(target) } }) { Text("Remove copy") } })
    }
    pending?.let { uri ->
        var name by remember(uri) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Keep a private copy?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Copy the selected file into Fieldkit. Choose a name (up to 48 letters, digits, spaces or _-. parentheses).")
                    OutlinedTextField(name, { if (it.length <= 48) name = it }, singleLine = true, label = { Text("Title") })
                }
            }, dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
            confirmButton = {
                TextButton({
                    val title = name.trim()
                    pending = null
                    change {
                        check(StatFs(root.absolutePath).availableBytes >= PDF_BYTES * 2)
                        checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            shelf.save(title, input) { ensureActive() }
                        }
                        withContext(Dispatchers.Main) { text.start() }
                    }
                }, enabled = pdfTitle(name)) { Text("Save copy") }
            })
    }
}

@Composable
private fun ColumnScope.PdfPages(state: PdfReaderState, book: PdfBook, comparison: PassageComparison, attach: (Passage) -> String?) {
    val context = LocalContext.current.applicationContext
    var number by rememberSaveable { mutableIntStateOf(state.start) }
    var retry by remember { mutableIntStateOf(0) }
    var enlarged by rememberSaveable { mutableStateOf(false) }
    var pages by remember { mutableIntStateOf(0) }
    key(number, retry, enlarged) {
        var page by remember { mutableStateOf<PdfResult?>(null) }
        var failed by remember { mutableStateOf(false) }
        var jump by remember { mutableStateOf("") }
        fun fail() { if (pdfAfterFailure(enlarged) == PdfAfterFailure.FitAgain) enlarged = false else failed = true }
        LaunchedEffect(Unit) {
            try { page = requestPdf(context, book, number, edge = pdfEdge(enlarged)).also { pages = it.count } }
            catch (_: Exception) { ensureActive(); fail() }
            catch (_: OutOfMemoryError) { fail() }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val result = page
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ number-- }, enabled = number > 1) { Text("Previous") }
                Text("$number / ${if (pages > 0) pages else "…"}")
                TextButton({ number++ }, enabled = pdfNextEnabled(number, pages, failed)) { Text("Next") }
            }
            if (failed) {
                Text("Page unavailable. Check memory and try again, or use another reader for protected or damaged documents.")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ retry++ }) { Text("Retry") }
                    TextButton({ enlarged = !enlarged }) { Text(if (enlarged) "Fit" else "Zoom") }
                }
            } else if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(jump, { if (it.length <= 10 && it.all(Char::isDigit)) jump = it },
                        Modifier.weight(1f), singleLine = true, label = { Text("Page") })
                    val target = jump.toIntOrNull() ?: 0
                    TextButton({ number = target }, enabled = target in 1..result.count) { Text("Go") }
                    TextButton({ enlarged = !enlarged }) { Text(if (enlarged) "Fit" else "Zoom") }
                }
                val image = checkNotNull(result.image)
                BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val width = minOf(maxWidth * if (enlarged) 2 else 1, 3000.dp * (image.width.toFloat() / image.height))
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        Image(image.asImageBitmap(), "${book.label}, page $number", Modifier.width(width).aspectRatio(image.width.toFloat() / image.height))
                    }
                }
                if (Build.VERSION.SDK_INT >= 35) {
                    Text("Extracted text only · first $PDF_TEXT characters per page. Scans and some text may be missing or out of order. Check the layout above.", color = Quiet)
                    Find(state.query, "Find in PDF · up to 80 characters") { if (it.length <= 80) state.setQuery(it, number) }
                    if (state.query.isNotBlank()) PdfFind(state, result.count) { if (number == it) retry++ else number = it }
                    key(state.query) {
                        val parts = remember { pdfPassages(book, number, result, state.query) }
                        if (parts.isNotEmpty()) PdfReview(parts, state.query.isNotBlank(), comparison, attach)
                        else if (state.query.isNotBlank()) Text("No usable match on this page. Clear Find to review other passages.", color = Quiet)
                    }
                    Text("Page $number · extracted text", color = Violet)
                    SelectionContainer { Text(result.text.ifBlank { "No text available." }) }
                } else Text("Page view only. Text search requires Android 15 or newer.", color = Quiet)
            }
        }
    }
}

@Composable
private fun ColumnScope.PdfReview(parts: List<Passage>, match: Boolean, comparison: PassageComparison, attach: (Passage) -> String?) {
    var reviewing by remember { mutableStateOf(false) }
    OutlinedButton({ reviewing = true }) { Text(if (match) "Review first match" else "Review page passages") }
    if (!reviewing) return
    var index by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val passage = parts[index]
    AlertDialog(onDismissRequest = { reviewing = false }, title = { Text("Passage ${index + 1} of ${parts.size}") },
        text = {
            key(index, error) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    error?.let { Text(it) }
                    Text(passage.title, color = Violet)
                    Text("Only this text goes to your draft. Sending keeps a copy in chat even if you remove the PDF.", color = Quiet)
                    if (parts.size > 1) Row {
                        TextButton({ index = (index - 1).coerceAtLeast(0) }, enabled = index > 0) { Text("Previous") }
                        TextButton({ index = (index + 1).coerceAtMost(parts.lastIndex) }, enabled = index < parts.lastIndex) { Text("Next") }
                    }
                    SelectionContainer { Text(passage.body) }
                    AddToComparison(comparison, passage) { reviewing = false }
                }
            }
        }, dismissButton = { TextButton({ reviewing = false }) { Text("Cancel") } },
        confirmButton = { TextButton({
            if (parts[index] == passage) error = attach(passage)
        }) { Text("Attach to chat") } })
}

@Composable
private fun PdfFind(state: PdfReaderState, count: Int, go: (Int) -> Unit) {
    val group = pdfGroup(state.cursor, count)
    if (state.searching) TextButton({ state.cancel() }) { Text("Cancel search") }
    else if (group != null) Button({ state.search(count) }) { Text("Search pages ${group.first}–${group.last}") }
    else Text("End of pages. Use From page 1 to search again.", color = Quiet)
    if (state.failed) Text("Search incomplete. Try again or jump to a different page.")
    state.found?.let { found ->
        if (found.hits.isEmpty()) Text("No matches in available text on pages ${found.pages.first}–${found.pages.last}.")
        found.hits.forEach { hit -> TextButton({ go(hit.page) }) { Text("Page ${hit.page} · ${hit.excerpt}") } }
    }
    if (state.cursor != 1) TextButton({ state.restart() }) { Text("From page 1") }
}
