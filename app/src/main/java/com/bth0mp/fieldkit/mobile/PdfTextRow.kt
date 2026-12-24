package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal fun copies(count: Int) = if (count == 1) "1 PDF" else "$count PDFs"

// What Library search and Ask library can read of the private copies. Null when there is nothing to say.
internal fun pdfTextStatus(supported: Boolean, searchable: Int, waiting: Int, scans: Int, unread: Int = 0): String? = when {
    searchable + waiting + scans == 0 -> null
    !supported -> "Searching inside PDFs needs Android 15 or newer."
    else -> listOfNotNull(
        "${copies(searchable)} searchable",
        "$waiting not searchable yet".takeIf { waiting > 0 },
        "$scans without text (scanned pages)".takeIf { scans > 0 },
        "${pageCount(unread)} could not be read in full".takeIf { unread > 0 }).joinToString(" · ")
}

// Said wherever a search leaves private copies out. Null when it leaves out none.
internal fun unsearchedNotice(supported: Boolean, unsearched: Int): String? = when {
    unsearched == 0 -> null
    supported -> "${copies(unsearched)} not searched. Open Library → PDF reader to make PDFs searchable."
    else -> "${copies(unsearched)} not searched. Searching inside PDFs needs Android 15 or newer."
}

@Composable
internal fun PdfTextRow(text: PdfTextPrep) {
    val reading = text.current
    val total = text.states.size
    if (reading != null) Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Making ${reading.title} searchable · ${text.percent}%", Modifier.weight(1f), color = Quiet)
            TextButton(text::pause, Modifier.heightIn(min = 48.dp)) { Text("Pause") }
        }
        LinearProgressIndicator({ text.percent / 100f }, Modifier.fillMaxWidth())
    } else pdfTextStatus(text.supported, text.sources.size, if (text.supported) text.waiting.size else total, text.scans, text.unread)?.let { status ->
        Column {
            Text(status, color = Quiet)
            if (text.failed.isNotEmpty()) Text("Could not read ${copies(text.failed.size)}: " +
                "${text.failed.joinToString(limit = 3) { it.title }}. A protected or damaged file may not open.", color = Violet)
            if (text.waiting.isNotEmpty()) OutlinedButton({ text.start() }, Modifier.heightIn(min = 48.dp)) {
                Text(if (text.failed.isEmpty()) "Make PDFs searchable" else "Try again")
            }
        }
    }
}
