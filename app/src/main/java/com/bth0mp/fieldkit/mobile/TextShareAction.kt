package com.bth0mp.fieldkit.mobile

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun TextShareAction(label: String, enabled: Boolean, current: () -> TextShare?) {
    val context = LocalContext.current
    var preview by remember { mutableStateOf<TextShare?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Action(Mark.Share, label, enabled) {
        preview = current()
        if (preview == null) error = "Use nonblank text up to $MAX_LENGTH UTF-16 units without invalid characters or unsupported controls. For a draft, select the text first."
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Sharing unavailable") },
            text = { Text(message) }, confirmButton = { TextButton({ error = null }) { Text("OK") } })
    }
    preview?.let { review ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("$label?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Android will receive this plain text. The app you choose may save it or send it online. Check for private details and quoted passages first.")
                    Text("Only this text · ${review.text.length} UTF-16 units", color = Violet)
                    Text(review.text)
                }
            },
            confirmButton = {
                TextButton({
                    if (preview === review) {
                        preview = null
                        val opened = review.open(if (enabled) current() else null) { text ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, text)
                            }
                            context.startActivity(Intent.createChooser(send, null))
                        }
                        if (!opened) error = "The text changed or Android sharing could not open. Review the text and try again."
                    }
                }) { Text("Choose app") }
            }, dismissButton = { TextButton({ preview = null }) { Text("Cancel") } })
    }
}
