package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.text.NumberFormat

@Composable
internal fun GuidePackDialog(pack: GuidePack, busy: Boolean, dismiss: () -> Unit, confirm: () -> Unit) {
    val canImport = !pack.finished && pack.count > 0
    val format = NumberFormat.getIntegerInstance()
    val skipped = pack.rows.size - pack.count + pack.omitted
    AlertDialog(onDismissRequest = dismiss, containerColor = Panel,
        title = { Text(if (pack.finished) "Import results" else "Review guide pack") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val state = if (pack.finished) "imported" else "ready"
                Text("${pack.count} $state · ${format.format(pack.bytes)} bytes · $skipped skipped", color = Violet)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!pack.finished) {
                    Text("Only ready files will be copied to this device. Existing files won’t change.")
                    Text("UTF-8 text or Markdown · 1 MB per file · 5 MB total", color = Quiet, fontSize = 13.sp)
                } else if (pack.count > 0) Text("Search Library to find text in your new guides offline.")
                if (pack.omitted > 0) Text("Only the first 20 files were checked. Select the remaining ${pack.omitted} separately.")
                pack.rows.forEach { row ->
                    HorizontalDivider(color = Rule)
                    Column {
                        Text(row.name, fontWeight = FontWeight.SemiBold)
                        if (row.size > 0) Text("${row.status} · ${format.format(row.size)} bytes", color = Violet, fontSize = 13.sp)
                        else Text("Skipped · ${row.status}", color = Quiet, fontSize = 13.sp)
                    }
                }
            }
        },
        dismissButton = { if (canImport) TextButton(dismiss, enabled = !busy) { Text("Cancel") } },
        confirmButton = {
            if (canImport) Button(confirm, enabled = !busy) { Text(if (busy) "Importing…" else "Import ${pack.count}") }
            else TextButton(dismiss) { Text("Done") }
        })
}
