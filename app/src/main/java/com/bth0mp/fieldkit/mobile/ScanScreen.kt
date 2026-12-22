package com.bth0mp.fieldkit.mobile

import android.net.Uri
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

@Composable
internal fun ColumnScope.ScanScreen(session: ScanSession, attaching: Boolean, ask: (Passage) -> String?) {
    val opened = session.opened
    val draft = session.draft
    var confirmation by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    fun confirm(text: String, action: () -> Unit) { confirmation = text to action }
    fun back() {
        when {
            session.busy -> session.cancel()
            opened != null && !attaching && !session.fromSearch -> session.opened = null
            opened == null && session.review -> session.review = false
            else -> { session.visible = false; session.opened = null }
        }
    }
    BackHandler { back() }
    confirmation?.let { (prompt, action) ->
        AlertDialog(onDismissRequest = { confirmation = null }, text = { Text(prompt, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ confirmation = null; action() }) { Text("Continue") } },
            dismissButton = { TextButton({ confirmation = null }) { Text("Cancel") } })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Action(Mark.Back, "Back", !session.committing) { back() }
        Text(when { opened != null -> "Saved scan"; session.review -> "Review text"; else -> "Scan or import" },
            Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (session.busy && !session.committing) TextButton(session::cancel) { Text("Cancel") }
    }
    if (session.message.isNotBlank()) AlertDialog(onDismissRequest = { session.message = "" },
        text = { Text(session.message) }, confirmButton = { TextButton({ session.message = "" }) { Text("OK") } })
    if (session.busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(if (session.committing) "Updating private copies…" else "Working…", color = Quiet)
        return
    }
    if (opened != null) {
        key(opened) { ScanReader(session, opened, attaching, ask) }
        return
    }
    if (!session.initialized) {
        Text("Open the private draft before adding a page.")
        TextButton(session::enter) { Text("Retry") }
        return
    }
    if (session.brokenDraft) {
        Text("The private draft cannot be restored. Retry or remove it before starting over.")
        TextButton(session::enter) { Text("Retry") }
        TextButton({ confirm("Discard the unreadable draft?", session::clear) }) { Text("Discard draft") }
        return
    }
    if (session.persisting && session.review) Text("Writing private draft…", color = Quiet)
    if (session.review && draft != null) {
        ScanReview(session, draft, ::confirm)
        return
    }
    val scope = rememberCoroutineScope()
    var number by rememberSaveable { mutableStateOf("1") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var capture by rememberSaveable { mutableStateOf<Uri?>(null) }
    val photo = rememberLauncherForActivityResult(LocalPhoto) { session.photo(it) }
    val pdf = rememberLauncherForActivityResult(LocalPhoto) { uri ->
        if (uri != null) session.pdf(number.toIntOrNull() ?: 1, uri = uri) else session.message = "Selection canceled."
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        session.photo(capture.takeIf { ok }, camera = true)
        capture = null
    }
    var preparing by remember { mutableStateOf(false) }
    fun cameraStart() {
        if (preparing) return
        preparing = true
        scope.launch {
            try {
                val uri = session.prepareCamera()
                capture = uri
                camera.launch(uri)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { capture = null; session.photo(null, camera = true) }
            finally { preparing = false }
        }
    }
    fun pick(isPdf: Boolean) {
        try {
            if (isPdf) pdf.launch(arrayOf("application/pdf"))
            else photo.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
        } catch (_: Exception) { session.message = "Local picker unavailable. Check file access." }
    }
    val pageNo = number.toIntOrNull() ?: 0
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (draft != null) {
            item { key(draft.bitmap) { ScanAdjust(session, draft, ::confirm) } }
            item {
                OutlinedButton({ confirm("Replace this draft and its edits only if a new camera photo succeeds?", ::cameraStart) }) { Text("Retake") }
                TextButton({ confirm("Discard the private draft and edits? Your original won’t change.", session::clear) }) { Text("Cancel and discard draft") }
            }
        } else {
            item {
                Text("One private draft is stored on this phone until you save or discard it. No original is modified. Up to 32 MiB per file.", color = Quiet)
                Button({ pick(false) }, Modifier.fillMaxWidth()) { Text("Choose photo") }
                OutlinedButton(::cameraStart, Modifier.fillMaxWidth()) { Text("Take photo with camera app") }
                OutlinedTextField(number, { if (it.length <= 9 && it.all(Char::isDigit)) number = it }, Modifier.fillMaxWidth(),
                    label = { Text("PDF page number") }, singleLine = true)
                OutlinedButton({ pick(true) }, Modifier.fillMaxWidth(), enabled = pageNo > 0) { Text("Choose PDF · snapshot one page") }
                // Up to $PDF_BOOKS copies, so they stay closed: an open list would bury the saved scans.
                if (session.books.isNotEmpty()) TextButton({ choosing = !choosing }) {
                    Text(if (choosing) "Hide Library PDFs" else "Use this page number in a Library PDF (${session.books.size})")
                }
            }
            if (choosing) items(session.books) { book -> TextButton({ session.pdf(pageNo, book) }, enabled = pageNo > 0) { Text(book.label) } }
        }
        item {
            HorizontalDivider(color = Rule)
            Text("Saved scans · ${session.entries.size}/$SCAN_LIMIT", style = MaterialTheme.typography.titleMedium)
            if (session.indexWarning.isNotBlank()) Text(session.indexWarning, color = Violet)
        }
        items(session.entries) { entry -> TextButton({ session.open(entry) }) { Text(entry.source.name + " · " + entry.source.projectKey.take(8)) } }
    }
}

@Composable
private fun ScanAdjust(session: ScanSession, draft: ScanDraft, confirm: (String, () -> Unit) -> Unit) {
    val page = draft.page
    var cropping by remember { mutableStateOf(false) }
    var horizontal by remember { mutableStateOf(0f..1f) }
    var vertical by remember { mutableStateOf(0f..1f) }
    val box = if (cropping) ScanBox((page.width * horizontal.start).toInt(), (page.height * vertical.start).toInt(),
        (page.width * horizontal.endInclusive).toInt(), (page.height * vertical.endInclusive).toInt())
        else ScanBox(0, 0, page.width, page.height)
    fun changing(action: () -> Unit) {
        if (page.lines.isEmpty()) action() else confirm("Replace current text and edits if successful? Image changes require new recognition.", action)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Private draft · ${page.width} × ${page.height}" + if (session.persisting) " · writing…" else "", color = Quiet)
        var tilt by remember { mutableStateOf<Float?>(null) }
        val angle = tilt
        if (angle != null) {
            val fit = straightenScale(page.width, page.height, angle)
            Image(draft.bitmap.asImageBitmap(), "Straighten preview", Modifier.fillMaxWidth().heightIn(max = 360.dp)
                .graphicsLayer(scaleX = fit, scaleY = fit, rotationZ = angle))
            Text("Straighten · %.1f°".format(angle))
            Slider(angle, { tilt = it }, valueRange = -15f..15f)
            Button({ changing { session.transform(box, false, angle) } }, enabled = angle != 0f) { Text("Apply angle") }
            TextButton({ tilt = null }) { Text("Cancel angle") }
            return@Column
        }
        ScanPicture(draft.bitmap, if (cropping) listOf(box) else emptyList(), "Draft page")
        if (!cropping) TextButton({ tilt = 0f }) { Text("Straighten") }
        if (cropping) {
            Text("Left and right edges")
            RangeSlider(horizontal, { horizontal = it })
            Text("Top and bottom edges")
            RangeSlider(vertical, { vertical = it })
            Button({ changing { session.transform(box, false) } }, enabled = box.right - box.left >= 24 && box.bottom - box.top >= 24) { Text("Apply crop") }
            TextButton({ cropping = false }) { Text("Cancel crop") }
            return@Column
        }
        Row {
            TextButton({ cropping = true }) { Text("Crop") }
            TextButton({ changing { session.transform(box, true) } }) { Text("Rotate 90°") }
        }
        if (page.lines.isNotEmpty()) {
            Button({ session.review = true }) { Text("Review text · ${page.kind}") }
            if (page.kind == "PDF text") Text("Embedded PDF text · up to $PDF_TEXT characters. Compare order and missing lines against the page.", color = Quiet)
        }
        Text("Tesseract · printed English only · on device. No image upload.")
        val problem = session.problem
        when {
            problem != null -> { Text(problem); TextButton(session::enter) { Text("Check again") } }
            !session.installed -> {
                Text("Optional English data · 4,113,088 bytes · Apache 2.0 · from raw.githubusercontent.com. Needs a connection once.", color = Quiet)
                OutlinedButton({ confirm("Download 4,113,088 bytes for English recognition now?", session::setup) }) { Text("Download English") }
            }
            else -> Button({ changing(session::recognize) }) { Text("Recognize English offline") }
        }
        TextButton({ changing(session::manual) }) { Text("Enter text manually") }
        Text("Back keeps this draft. Only Save adds a searchable page.", color = Quiet)
    }
}

@Composable
private fun ColumnScope.ScanReview(session: ScanSession, draft: ScanDraft, confirm: (String, () -> Unit) -> Unit) {
    val page = draft.page
    val pending = page.lines.count { it.pending }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            OutlinedTextField(page.title, { if (it.length <= 64) session.edit(page.copy(title = it)) },
                Modifier.fillMaxWidth(), singleLine = true, label = { Text("Page title") })
            Text("${page.kind} · compare every line. Confirm numbers and low confidence or mark unclear. Unclear text becomes [unclear] in search and Ask.")
            if (page.kind == "PDF text") Text("Extracted text can omit or reorder content. Full-page box means no finer bounds.", color = Quiet)
            ScanPicture(draft.bitmap, emptyList(), "Page for comparison")
        }
        itemsIndexed(page.lines) { index, line ->
            fun update(next: ScanLine) {
                val lines = page.lines.toMutableList().apply { set(index, next) }
                if (lines.sumOf { it.value.length } + lines.size - 1 <= PDF_TEXT) session.edit(page.copy(lines = lines))
                else session.message = "Limit: $PDF_TEXT characters. Shorten the transcript first."
            }
            val box = line.box
            val w = box.right - box.left
            val h = box.bottom - box.top
            HorizontalDivider(color = Rule)
            Text("Region ${index + 1}" + (if (page.kind == "OCR") " · confidence ${line.confidence}/100" else "") +
                (if (line.pending) " · check required" else if (line.unclear) " · unclear" else ""), color = if (line.pending) Violet else Quiet)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val width = minOf(maxWidth, 380.dp * (w.toFloat() / h))
                Canvas(Modifier.size(width.coerceAtLeast(1.dp), (width * (h.toFloat() / w)).coerceIn(1.dp, 380.dp))) {
                    drawImage(draft.bitmap.asImageBitmap(), IntOffset(box.left, box.top), IntSize(w, h), IntOffset.Zero,
                        IntSize(size.width.toInt(), size.height.toInt()))
                }
            }
            if (line.raw.isNotEmpty()) Text("Read: ${line.raw}")
            OutlinedTextField(line.value, { update(line.revise(it)) },
                Modifier.fillMaxWidth(), label = { Text(if (line.edit == null) "Correct text" else "Your edit") }, maxLines = 8)
            if (line.needsCheck && !line.unclear) TextButton({ update(line.copy(checked = !line.checked)) }, enabled = line.value.isNotBlank()) {
                Text(if (line.checked) "Verified · undo" else "I checked this against the image")
            }
            TextButton({ update(line.copy(unclear = !line.unclear, checked = false)) }) { Text(if (line.unclear) "Review again" else "Mark unclear") }
        }
        item {
            if (pending > 0) TextButton({ scope.launch { list.scrollToItem(1 + page.lines.indexOfFirst { it.pending }) } }) { Text("Review required · $pending remaining") }
            if (page.title.isBlank()) Text("Enter a page title first.")
            Button({ confirm("Approve this transcript and save a private image with recognition and edits? Only approved text is searchable.", session::save) },
                enabled = page.ready) { Text("Save approved page") }
            TextButton({ session.review = false }) { Text("Back to image") }
        }
    }
}
