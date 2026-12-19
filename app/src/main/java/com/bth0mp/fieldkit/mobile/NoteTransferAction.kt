package com.bth0mp.fieldkit.mobile

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.input.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

internal sealed interface NoteTransferStep {
    object Import : NoteTransferStep
    class Unlock(val uri: Uri) : NoteTransferStep
    class Review(val body: String) : NoteTransferStep
    class Export(val note: Note) : NoteTransferStep
    class Destination(val bytes: ByteArray) : NoteTransferStep
    object Exported : NoteTransferStep
    object Unverified : NoteTransferStep
}

// Use in the Notes list for import and the selected note's reader for export.
@Composable
internal fun NoteTransferAction(model: NotebookModel) {
    val exporting = model.selected != null
    val title = if (exporting) "Export encrypted note" else "Import encrypted note"
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::openTransfer)
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"), model::writeTransfer
    )
    TextButton(onClick = model::startTransfer,
        enabled = !model.busy && (exporting || (model.notes?.size ?: 100) < 100)) { Text(title) }
    val step = model.transfer ?: return
    // Never use rememberSaveable or rememberTextFieldState for these fields.
    val password = remember(step) { TextFieldState() }
    val confirmation = remember(step) { TextFieldState() }
    var pickerError by remember(step) { mutableStateOf(false) }
    val done = step == NoteTransferStep.Exported || step == NoteTransferStep.Unverified
    val mismatch = exporting && confirmation.text.isNotEmpty() && !password.text.contentEquals(confirmation.text)
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = model::cancelTransfer,
        title = { Text(if (step is NoteTransferStep.Review) "Review imported note" else title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (model.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (done) {
                    Text(if (step == NoteTransferStep.Exported) "Encrypted note exported."
                        else "The export could not be verified. Delete that file and export again.")
                } else {
                    Text("Only the file is encrypted. Notes saved on this phone are stored as plain text.")
                    if (step is NoteTransferStep.Review) {
                        Text("Saving creates a new note. Nothing will be replaced.", color = Violet)
                        HorizontalDivider()
                        Text(step.body)
                    } else {
                        Text("There is no password recovery. Cloud-backed file providers may sync the encrypted file.", color = Quiet)
                    }
                    if (step is NoteTransferStep.Export || step is NoteTransferStep.Unlock) {
                        if (exporting) Text("Use a unique passphrase of $PASSPHRASE_MIN to $PASSPHRASE_MAX characters.")
                        TransferPassword(password, "Password", if (exporting) PASSPHRASE_MAX else NoteTransfer.MAX_PASSWORD)
                        if (exporting) TransferPassword(confirmation, "Confirm password", PASSPHRASE_MAX)
                        if (mismatch) Text("Passwords do not match.", color = MaterialTheme.colorScheme.error)
                    }
                    if (pickerError) Text("No file picker available on this phone.")
                }
            }
        },
        confirmButton = {
            if (!model.busy) when (step) {
                NoteTransferStep.Import, is NoteTransferStep.Destination -> TextButton(onClick = {
                    try {
                        if (exporting) create.launch("note.fknt") else open.launch(arrayOf("*/*"))
                    } catch (_: ActivityNotFoundException) {
                        pickerError = true
                    }
                }) { Text(if (exporting) "Choose destination" else "Choose file") }
                is NoteTransferStep.Export, is NoteTransferStep.Unlock -> TextButton(
                    enabled = password.text.isNotBlank() && (!exporting || passphraseLengthOk(password.text.length) && confirmation.text.isNotEmpty() && !mismatch),
                    onClick = { model.submitPassword(password.takeChars(), confirmation.takeChars()) }
                ) { Text(if (exporting) "Encrypt" else "Decrypt for review") }
                is NoteTransferStep.Review -> TextButton(onClick = model::saveReviewedNote) { Text("Save as new note") }
                NoteTransferStep.Exported, NoteTransferStep.Unverified -> TextButton(onClick = model::cancelTransfer) { Text("Done") }
            }
        },
        dismissButton = {
            if (!model.busy && !done) TextButton(onClick = model::cancelTransfer) { Text("Cancel") }
        }
    )
}

private fun TextFieldState.takeChars(): CharArray {
    val value = text
    return CharArray(value.length) { value[it] }.also { clearText() }
}

@Composable
private fun TransferPassword(state: TextFieldState, label: String, max: Int) {
    Text(label)
    BasicSecureTextField(
        state = state,
        inputTransformation = InputTransformation.maxLength(max),
        textObfuscationMode = TextObfuscationMode.Hidden,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current),
        modifier = Modifier.fillMaxWidth().border(1.dp, Quiet, MaterialTheme.shapes.small)
            .padding(16.dp).semantics { contentDescription = label }
    )
}
