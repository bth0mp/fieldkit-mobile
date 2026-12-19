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
    class Review(val bodies: List<String>) : NoteTransferStep
    class Export(val note: Note) : NoteTransferStep
    class ExportAll(val notes: List<Note>) : NoteTransferStep
    class Destination(val bytes: ByteArray, val count: Int, val all: Boolean) : NoteTransferStep
    class Exported(val count: Int, val all: Boolean) : NoteTransferStep
    class Unverified(val all: Boolean) : NoteTransferStep
    class Added(val count: Int) : NoteTransferStep
}

private const val REVIEW_LINES = 12

private fun NoteTransferStep.exportsAll() = when (this) {
    is NoteTransferStep.ExportAll -> true
    is NoteTransferStep.Destination -> all
    is NoteTransferStep.Exported -> all
    is NoteTransferStep.Unverified -> all
    else -> false
}

// Use in the Notes list for import and export of all notes, and the selected note's reader for export.
@Composable
internal fun NoteTransferAction(model: NotebookModel) {
    val exporting = model.selected != null
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), model::openTransfer)
    val create = rememberLauncherForActivityResult(
        LocalDocument("application/octet-stream"), model::writeTransfer
    )
    if (exporting) {
        TextButton(onClick = model::startTransfer, enabled = !model.busy) { Text("Export encrypted note") }
    } else {
        TextButton(onClick = model::startTransfer,
            enabled = !model.busy && (model.notes?.size ?: NOTE_LIMIT) < NOTE_LIMIT) { Text("Import encrypted note") }
        TextButton(onClick = model::startExportAll,
            enabled = !model.busy && model.notes?.isNotEmpty() == true) { Text("Export all notes") }
    }
    val step = model.transfer ?: return
    // Never use rememberSaveable or rememberTextFieldState for these fields.
    val password = remember(step) { TextFieldState() }
    val confirmation = remember(step) { TextFieldState() }
    var pickerError by remember(step) { mutableStateOf(false) }
    val encrypting = step is NoteTransferStep.Export || step is NoteTransferStep.ExportAll
    val done = step is NoteTransferStep.Exported || step is NoteTransferStep.Unverified || step is NoteTransferStep.Added
    val mismatch = encrypting && confirmation.text.isNotEmpty() && !password.text.contentEquals(confirmation.text)
    val room = roomFor(model.notes?.size ?: NOTE_LIMIT, (step as? NoteTransferStep.Review)?.bodies?.size ?: 0)
    val title = when {
        step is NoteTransferStep.Review -> if (step.bodies.size == 1) "Review imported note" else "Review imported notes"
        step is NoteTransferStep.Import || step is NoteTransferStep.Unlock || step is NoteTransferStep.Added ->
            "Import encrypted note"
        step.exportsAll() -> "Export all notes"
        else -> "Export encrypted note"
    }
    fun pick(launch: () -> Unit) {
        try { launch() } catch (_: ActivityNotFoundException) { pickerError = true }
    }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = model::cancelTransfer,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (model.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (done) {
                    Text(when (step) {
                        is NoteTransferStep.Exported ->
                            if (step.all) "Encrypted notes exported: ${step.count}." else "Encrypted note exported."
                        is NoteTransferStep.Added -> if (step.count == 1) "Added 1 note." else "Added ${step.count} notes."
                        else -> "The export could not be verified. Delete that file and export again."
                    })
                } else {
                    Text("Only the file is encrypted. Notes saved on this phone are stored as plain text.")
                    if (step is NoteTransferStep.Review) {
                        val count = step.bodies.size
                        Text(if (count == 1) "Saving creates a new note. Nothing will be replaced."
                            else "Saving adds $count new notes. Nothing will be replaced.", color = Violet)
                        if (!room) Text("Not enough room. Delete notes first.", color = MaterialTheme.colorScheme.error)
                        HorizontalDivider()
                        if (count == 1) Text(step.bodies.single())
                        else {
                            step.bodies.take(REVIEW_LINES).forEach { body ->
                                Text(body.lineSequence().first { it.isNotBlank() }, maxLines = 1)
                            }
                            if (count > REVIEW_LINES) Text("…and ${count - REVIEW_LINES} more")
                        }
                    } else {
                        if (step is NoteTransferStep.ExportAll) Text("This file holds ${step.notes.size} notes.")
                        Text("There is no password recovery. Cloud-backed file providers may sync the encrypted file.", color = Quiet)
                    }
                    if (encrypting || step is NoteTransferStep.Unlock) {
                        if (encrypting) Text("Use a unique passphrase of $PASSPHRASE_MIN to $PASSPHRASE_MAX characters.")
                        TransferPassword(password, "Password", if (encrypting) PASSPHRASE_MAX else NoteTransfer.MAX_PASSWORD)
                        if (encrypting) TransferPassword(confirmation, "Confirm password", PASSPHRASE_MAX)
                        if (mismatch) Text("Passwords do not match.", color = MaterialTheme.colorScheme.error)
                    }
                    if (pickerError) Text("No file picker available on this phone.")
                }
            }
        },
        confirmButton = {
            if (!model.busy) when (step) {
                NoteTransferStep.Import -> TextButton(onClick = { pick { open.launch(arrayOf("*/*")) } }) {
                    Text("Choose file")
                }
                is NoteTransferStep.Destination -> TextButton(onClick = {
                    pick { create.launch(if (step.all) "notes.fknt" else "note.fknt") }
                }) { Text("Choose destination") }
                is NoteTransferStep.Export, is NoteTransferStep.ExportAll, is NoteTransferStep.Unlock -> TextButton(
                    enabled = password.text.isNotBlank() && (!encrypting || passphraseLengthOk(password.text.length) &&
                        confirmation.text.isNotEmpty() && !mismatch && Charsets.UTF_8.newEncoder().canEncode(password.text)),
                    onClick = { model.submitPassword(password.takeChars(), confirmation.takeChars()) }
                ) { Text(if (encrypting) "Encrypt" else "Decrypt for review") }
                is NoteTransferStep.Review -> TextButton(onClick = model::saveReviewedNote, enabled = room) {
                    Text(if (step.bodies.size == 1) "Save as new note" else "Add ${step.bodies.size} notes")
                }
                is NoteTransferStep.Exported, is NoteTransferStep.Unverified, is NoteTransferStep.Added ->
                    TextButton(onClick = model::cancelTransfer) { Text("Done") }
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
