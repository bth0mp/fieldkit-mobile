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

@Composable
internal fun ColumnScope.PdfReader(comparison: PassageComparison, attach: (Passage) -> String?, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val root = remember { File(context.noBackupFilesDir, "pdf-v1") }
    val shelf = remember { PdfShelf(root) }
    var books by remember { mutableStateOf<List<PdfBook>?>(null) }
    var open by remember { mutableStateOf<PdfBook?>(null) }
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
        try { books = withContext(Dispatchers.IO) { shelf.books() } }
        catch (_: Exception) { ensureActive(); message = "Could not read private copies." }
    }
    fun back() { if (open != null) open = null else close() }
    BackHandler { back() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Action(Mark.Back, "Back") { back() }
        Text(open?.label ?: "PDF reader", style = MaterialTheme.typography.titleLarge, maxLines = 2)
    }
    val book = open
    if (book != null) {
        key(book) { PdfPages(book, comparison, attach) }
        return
    }
    fun change(action: suspend CoroutineScope.() -> Unit) {
        if (work != null) return
        message = ""
        work = scope.launch {
            try { withContext(Dispatchers.IO, action) }
            catch (_: CancellationException) { message = "Stopped. Check the list for any completed copy." }
            catch (_: Exception) { message = "Could not finish. Check access, storage, file type and size, then try again." }
            finally { work = null; refresh++ }
        }
    }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Up to $PDF_BOOKS private copies · 32 MiB each. Use Library → Scan or import to review and index a page. Password-protected or damaged files may not open.", color = Quiet)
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
                    TextButton({ open = item }, Modifier.weight(1f), enabled = work == null) { Text(item.label) }
                    Action(Mark.Close, "Remove ${item.label}", work == null) { remove = item }
                }
            }
        }
    }
    remove?.let { target ->
        AlertDialog(onDismissRequest = { remove = null }, title = { Text("Remove private copy?") },
            text = { Text("${target.label}\nThe original file will not change.") },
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
                    }
                }, enabled = pdfTitle(name)) { Text("Save copy") }
            })
    }
}

@Composable
private fun ColumnScope.PdfPages(book: PdfBook, comparison: PassageComparison, attach: (Passage) -> String?) {
    val context = LocalContext.current.applicationContext
    var number by remember { mutableIntStateOf(1) }
    var term by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    key(number, retry) {
        var page by remember { mutableStateOf<PdfResult?>(null) }
        var failed by remember { mutableStateOf(false) }
        var jump by remember { mutableStateOf("") }
        var enlarged by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try { page = requestPdf(context, book, number) }
            catch (_: Exception) { ensureActive(); failed = true }
            catch (_: OutOfMemoryError) { failed = true }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val result = page
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ number-- }, enabled = number > 1) { Text("Previous") }
                Text("$number / ${result?.count ?: "…"}")
                TextButton({ number++ }, enabled = number < (result?.count ?: 0)) { Text("Next") }
            }
            if (failed) {
                Text("Page unavailable. Check memory and try again, or use another reader for protected or damaged documents.")
                TextButton({ retry++ }) { Text("Retry") }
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
                    Find(term, "Find in PDF · up to 80 characters") { if (it.length <= 80) term = it }
                    if (term.isNotBlank()) key(term) {
                        PdfFind(book, number, result.count, term.trim()) { if (number == it) retry++ else number = it }
                    }
                    key(term) {
                        val parts = remember { pdfPassages(book, number, result, term) }
                        if (parts.isNotEmpty()) PdfReview(parts, term.isNotBlank(), comparison, attach)
                        else if (term.isNotBlank()) Text("No usable match on this page. Clear Find to review other passages.", color = Quiet)
                    }
                    Text("Page $number · extracted text", color = Violet)
                    SelectionContainer { Text(result.text.ifBlank { "No text available." }) }
                } else Text("Page view only. Text search requires Android 15 or newer.", color = Quiet)
            }
        }
    }
}

@Composable
private fun PdfReview(parts: List<Passage>, match: Boolean, comparison: PassageComparison, attach: (Passage) -> String?) {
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
private fun PdfFind(book: PdfBook, page: Int, count: Int, query: String, go: (Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var start by remember { mutableIntStateOf(page) }
    var hits by remember { mutableStateOf<List<PdfHit>?>(null) }
    var work by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    val range = pdfRange(start, count)
    if (work != null) {
        TextButton({ work?.cancel() }) { Text("Cancel search") }
    } else {
        Button({
            failed = false
            hits = null
            work = scope.launch {
                try { hits = requestPdf(context, book, start, query).hits }
                catch (_: Exception) { ensureActive(); failed = true }
                catch (_: OutOfMemoryError) { failed = true }
                finally { work = null }
            }
        }) { Text("Search pages $start–${range.last}") }
        if (failed) Text("Search incomplete. Try again or jump to a different page.")
        hits?.let { found ->
            if (found.isEmpty()) Text("No matches in available text on pages $start–${range.last}.")
            found.forEach { hit -> TextButton({ go(hit.page) }) { Text("Page ${hit.page} · ${hit.excerpt}") } }
            if (range.last < count) TextButton({ start = range.last + 1; hits = null }) { Text("Next group") }
            if (start != 1) TextButton({ start = 1; hits = null }) { Text("From page 1") }
        }
    }
}
