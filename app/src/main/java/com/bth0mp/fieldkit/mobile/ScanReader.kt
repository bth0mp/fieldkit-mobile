package com.bth0mp.fieldkit.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun ScanPicture(bitmap: Bitmap, boxes: List<ScanBox>, description: String) {
    var zoom by remember(bitmap) { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.primary
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val ratio = bitmap.width.toFloat() / bitmap.height
        val width = minOf(maxWidth * if (zoom) 3 else 1, 3600.dp * ratio)
        Box(Modifier.horizontalScroll(rememberScrollState())) {
            Image(bitmap.asImageBitmap(), description, Modifier.width(width).aspectRatio(ratio).drawWithContent {
                drawContent()
                val sx = size.width / bitmap.width
                val sy = size.height / bitmap.height
                for (box in boxes) {
                    val start = Offset(box.left * sx, box.top * sy)
                    val extent = Size((box.right - box.left) * sx, (box.bottom - box.top) * sy)
                    drawRect(color.copy(alpha = .23f), start, extent)
                    drawRect(color, start, extent, style = Stroke(1.5.dp.toPx()))
                }
            }, contentScale = ContentScale.FillBounds)
        }
    }
    TextButton({ zoom = !zoom }) { Text(if (zoom) "Fit page" else "Zoom · scroll to inspect") }
}

@Composable
private fun ScanEdition(entry: ScanEntry) {
    Text(entry.page.label, style = MaterialTheme.typography.titleMedium)
    val pdf = entry.page.pdf
    if (pdf != null) Text(when {
        pdf.name.isEmpty() -> "PDF snapshot only · ${pdf.digest.take(10)} · original not tracked"
        entry.stale -> "Stale edition · PDF changed or unavailable. Showing the saved image only."
        else -> "Saved PDF snapshot · edition ${pdf.digest.take(10)}"
    }, color = if (entry.stale) Violet else Quiet)
    if (entry.page.kind == "OCR") Text("On-device OCR · verify numbers against the image.", color = Quiet)
}

@Composable
internal fun ScanOriginal(citation: Citation, other: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val result by produceState<Result<Pair<ScanEntry, Bitmap>?>?>(null, citation) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.scanStore().find(citation.link.key)?.let { entry ->
                    require(entry.regions(citation).isNotEmpty())
                    entry to entry.loadImage().bitmap
                }
            }
        }
    }
    val state = result
    val found = state?.getOrNull()
    when {
        state == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        state.isFailure -> Text("Saved scan changed or unavailable. Cannot verify this region.")
        found == null -> other()
        else -> Column(Modifier.verticalScroll(rememberScrollState())) {
            val (entry, image) = found
            val boxes = remember(entry, citation) { entry.regions(citation) }
            ScanEdition(entry)
            ScanPicture(image, boxes, "Saved scan · cited regions highlighted")
            SelectionContainer { Text(citation.saved) }
            entry.page.lines.filter { it.box in boxes && (it.edit != null || it.unclear) }.forEach {
                Text(if (it.unclear) "Unclear · excluded from transcript" else "Before edit: ${it.raw}", color = Quiet)
            }
        }
    }
}

@Composable
internal fun ColumnScope.ScanReader(session: ScanSession, entry: ScanEntry, attaching: Boolean, ask: (Passage) -> String?) {
    var deleting by remember { mutableStateOf(false) }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete this scan?") },
        text = { Text("Removes its image, transcript and edits. Chat excerpts stay but won’t open the image. Originals are unchanged.") },
        confirmButton = { TextButton({ deleting = false; session.remove(entry) }) { Text("Delete scan") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
    val image by produceState<Result<Bitmap>?>(null, entry) {
        value = withContext(Dispatchers.IO) { runCatching { entry.loadImage().bitmap } }
    }
    val doc = remember(entry) { entry.document }
    val query = session.match
    val ranges = remember(doc, query) { entry.page.matches(query) }
    var index by remember(doc, query) { mutableIntStateOf(0) }
    var details by remember { mutableStateOf(false) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScanEdition(entry)
        if (!attaching) TextButton({ deleting = true }) { Text("Delete scan") }
        val bitmap = image?.getOrNull()
        if (bitmap == null) {
            if (image == null) LinearProgressIndicator() else Text("Saved image missing or changed. Cannot verify the transcript.")
            return@Column
        }
        OutlinedTextField(query, { if (it.length <= 950) session.match = it }, Modifier.fillMaxWidth(),
            label = { Text("Find in scan · clear for page passages") }, singleLine = true)
        if (query.isNotEmpty()) TextButton({ session.match = "" }) { Text("Read page passages") }
        if (ranges.isEmpty()) { Text("No match."); return@Column }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ index-- }, enabled = index > 0) { Text("Previous") }
            Text("${index + 1} / ${ranges.size}" + if (ranges.size == 1000) "+" else "")
            TextButton({ index++ }, enabled = index < ranges.lastIndex) { Text("Next") }
        }
        val range = ranges[index]
        val passage = remember(entry, query, index) { entry.passage(query, index) }
        // The picture marks only the match, not the text around it.
        val boxes = remember(doc, range) {
            val match = doc.slice(doc.title, range.first, range.last + 1)
            entry.regions(Citation(match.links.single(), match.body))
        }
        ScanPicture(bitmap, boxes, if (query.isBlank()) "Saved scan · selected passage highlighted" else "Saved scan · match highlighted")
        SelectionContainer { Text(passage.body) }
        Text("Only the text above will be attached. No image or automatic send.", color = Quiet)
        Button({ session.message = ask(passage).orEmpty() }) {
            Text(when { attaching -> "Attach passage"; query.isNotBlank() -> "Ask about this match"; else -> "Ask this page" })
        }
        TextButton({ details = !details }) { Text(if (details) "Hide recognition and edits" else "Show recognition and edits") }
        val attached = remember(entry, passage) { entry.regions(Citation(passage.links.single(), passage.body)) }
        if (details) entry.page.lines.filter { it.box in attached }.forEach { line ->
            Text(if (line.unclear) "Unclear · not indexed as read: ${line.raw}" else "Original text: ${line.raw}", color = Quiet)
            line.edit?.let { Text("Edit: $it") }
        }
    }
}
