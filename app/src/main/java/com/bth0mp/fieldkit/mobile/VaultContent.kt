package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.security.GeneralSecurityException

private fun ContentResolver.readSelected(uri: Uri, max: Int, lease: VaultLease): ByteArray =
    checkNotNull(openInputStream(uri)).use { readVaultBytes(it, max, lease::checkLive) }

private fun ContentResolver.readFileCopy(uri: Uri, lease: VaultLease): VaultItem {
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    val metadata = query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndex(OpenableColumns.SIZE)
        val title = if (name < 0) null else cursor.getString(name)
        val declared = if (size < 0 || cursor.isNull(size)) null else cursor.getLong(size)
        title to declared
    }
    lease.checkLive()
    val bytes = checkNotNull(openInputStream(uri)).use { readVaultFile(it, metadata?.second, lease::checkLive) }
    return VaultItem(copyTitle(metadata?.first, "Local file"), false, bytes)
}

private fun copyTitle(text: String?, fallback: String) = text.orEmpty().trim().take(120)
    .filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
    .trimEnd { it.isHighSurrogate() }.ifBlank { fallback }

private fun ContentResolver.writeBackup(uri: Uri, bytes: ByteArray, lease: VaultLease) {
    lease.checkLive()
    checkNotNull(openInputStream(uri)).use { check(it.read() == -1) }
    lease.checkLive()
    checkNotNull(openOutputStream(uri, "w")).use { out ->
        var offset = 0
        while (offset < bytes.size) {
            lease.checkLive()
            val length = minOf(8192, bytes.size - offset)
            out.write(bytes, offset, length)
            offset += length
        }
    }
    check(readSelected(uri, ARCHIVE_LIMIT, lease).contentEquals(bytes))
}

private enum class PanelMode { List, Notes, Read, Review, Export, Restore }

// Activity-local only: no ViewModel, saved-state keys, search provider, cache or outgoing intent.
private class VaultUi(val lease: VaultLease, val scope: CoroutineScope) {
    lateinit var disk: VaultDisk
    lateinit var base: VaultSnapshot
    var records by mutableStateOf(emptyList<VaultItem>())
    var mode by mutableStateOf(PanelMode.List)
    var ready by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("")
    var notes by mutableStateOf(emptyList<Note>())
    var offset by mutableIntStateOf(0)
    var selected by mutableStateOf<VaultItem?>(null)
    var incoming by mutableStateOf(emptyList<VaultItem>())
    var reviewed by mutableStateOf(emptyList<VaultItem>())

    fun home(message: String = "") {
        mode = PanelMode.List
        notes = emptyList()
        selected = null
        incoming = emptyList()
        reviewed = emptyList()
        status = message
    }

    fun <T> work(error: String, action: () -> T, accept: (T) -> Unit) {
        if (busy || !lease.live) return
        busy = true
        status = ""
        scope.launch {
            try {
                val result = runInterruptible(Dispatchers.IO) { lease.checkLive(); action() }
                lease.deliverIfLive(result, accept)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is GeneralSecurityException && mode != PanelMode.Restore) {
                    ready = false
                    status = "Vault locked for access. Key unavailable, expired or data damaged. Lock and retry. A lost key cannot be replaced; restore a portable backup on a clean installation."
                } else status = error
            } finally { busy = false }
        }
    }

    fun review(input: List<VaultItem>) {
        val resolved = resolveCopies(records, input)
        incoming = input
        reviewed = resolved
        mode = PanelMode.Review
    }

    fun loadNotes(app: Application, page: Int) {
        work("Could not read saved notes.", { vaultSourceNotes(app, page) }) {
            offset = page
            notes = it
            mode = PanelMode.Notes
        }
    }

    fun commit() {
        val prior = base
        val copies = incoming
        work("Copy failed. Check space and reopen. Originals were not removed.", {
            disk.append(prior, copies).let { it to it.items }
        }) {
            base = it.first
            records = it.second
            home("Verified and saved ${copies.size} private copies. Originals remain outside.")
        }
    }
}

private const val CAPACITY = "Cannot add these copies. Check the input and limits: 48 items, 1 MiB each, 2 MiB total."

@Composable
internal fun VaultContent(lease: VaultLease, request: VaultRequest, lock: () -> Unit, open: () -> VaultDisk) {
    val app = LocalContext.current.applicationContext as Application
    val resolver = app.contentResolver
    val scope = rememberCoroutineScope()
    val ui = remember(lease) { VaultUi(lease, scope) }
    LaunchedEffect(ui) {
        ui.work("Cannot open vault or selected file. Check storage, access and size. No originals removed.", {
            val disk = open()
            val base = disk.read()
            val file = if (request.action == VaultAction.FileCopy) resolver.readFileCopy(checkNotNull(request.uri), lease) else null
            Triple(disk, base, file)
        }) { (disk, base, file) ->
            ui.disk = disk
            ui.base = base
            ui.records = base.items
            ui.ready = true
            when (request.action) {
                VaultAction.Browse -> ui.home()
                VaultAction.FileCopy -> try { ui.review(listOf(checkNotNull(file))) } catch (_: IllegalArgumentException) { ui.home(CAPACITY) }
                VaultAction.Export -> ui.mode = PanelMode.Export
                VaultAction.Restore -> ui.mode = PanelMode.Restore
            }
        }
    }
    BackHandler(ui.ready && !ui.busy && ui.mode != PanelMode.List) { ui.home() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Private preview", Modifier.weight(1f).padding(vertical = 12.dp), color = Violet)
        Button(lock) { Text(if (ui.busy) "Cancel & lock" else "Lock now") }
    }
    if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (ui.status.isNotEmpty()) Text(ui.status, color = Violet)
    if (!ui.ready) return
    key(ui.mode, ui.offset) {
        if (ui.mode == PanelMode.Export || ui.mode == PanelMode.Restore) {
            PortablePanel(ui, resolver, checkNotNull(request.uri))
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
            if (ui.mode != PanelMode.List) item {
                TextButton({ ui.home() }, enabled = !ui.busy) { Text("Back to vault") }
            }
            when (ui.mode) {
                PanelMode.List -> {
                    item {
                        Text("Private copies · ${ui.records.size}/48", style = MaterialTheme.typography.headlineSmall)
                        Text("Lock before selecting files or backups. Copies do not hide originals.", color = Quiet)
                        OutlinedButton({ ui.loadNotes(app, 0) }, enabled = !ui.busy) { Text("Copy a saved note") }
                    }
                    items(ui.records) { item ->
                        Surface(onClick = { ui.selected = item; ui.mode = PanelMode.Read }, enabled = !ui.busy, color = Panel) {
                            Text(item.summary(), Modifier.fillMaxWidth().padding(16.dp))
                        }
                    }
                }
                PanelMode.Read -> item { PrivateReader(checkNotNull(ui.selected)) }
                PanelMode.Notes -> {
                    item { Text(if (ui.notes.isEmpty()) "No saved notes here." else "Choose a saved note. Drafts and history stay outside.") }
                    items(ui.notes.take(20)) { note ->
                        val title = copyTitle(note.text.trim().substringBefore('\n'), "Saved note")
                        OutlinedButton({
                            try { ui.review(listOf(VaultItem(title, true, note.text.toByteArray()))) }
                            catch (_: IllegalArgumentException) { ui.status = CAPACITY }
                        }, enabled = !ui.busy) { Text("${note.id} · $title") }
                    }
                    if (ui.offset > 0) item { TextButton({ ui.loadNotes(app, ui.offset - 20) }, enabled = !ui.busy) { Text("Previous") } }
                    if (ui.notes.size > 20) item { TextButton({ ui.loadNotes(app, ui.offset + 20) }, enabled = !ui.busy) { Text("Next") } }
                }
                PanelMode.Review -> {
                    item {
                        Text("Review private copies", style = MaterialTheme.typography.titleLarge)
                        Text("Keep both on name conflicts. Nothing will be replaced or removed. Ordinary originals remain visible.")
                    }
                    items(ui.reviewed.size) { index ->
                        val original = ui.incoming[index]
                        val copy = ui.reviewed[index]
                        Column {
                            if (original.title != copy.title) Text("Rename incoming: ${original.title} →", color = Violet)
                            Text(copy.summary())
                            if (copy.note) Text(copy.bytes.decodeToString(), maxLines = 4, color = Quiet)
                        }
                    }
                    item { Button(ui::commit, enabled = !ui.busy) { Text("Confirm and save ${ui.reviewed.size} copies") } }
                }
                else -> Unit
            }
        }
    }
}

private fun VaultItem.summary() = "${if (note) "Note" else "File"} · ${bytes.size} bytes\n$title"

@Composable
private fun PrivateReader(item: VaultItem) {
    Text(item.summary(), style = MaterialTheme.typography.titleLarge)
    if (item.note) Text(item.bytes.decodeToString()) else {
        var offset by remember { mutableIntStateOf(0) }
        val end = minOf(offset + 1024, item.bytes.size)
        val block = remember(offset) { item.bytes.copyOfRange(offset, end) }
        var hex by remember { mutableStateOf(false) }
        Text("Bytes ${offset + 1}–$end · ${if (hex) "Hex" else "UTF-8 preview"}", color = Quiet)
        TextButton({ hex = !hex }) { Text(if (hex) "Show text" else "Show hex") }
        Row {
            TextButton({ offset -= 1024 }, enabled = offset > 0) { Text("Previous") }
            TextButton({ offset = end }, enabled = end < item.bytes.size) { Text("Next") }
        }
        Text(remember(block, hex) { if (hex) block.joinToString(" ") { (it.toInt() and 255).toString(16).padStart(2, '0') } else block.decodeToString() })
    }
}

@Composable
private fun PortablePanel(ui: VaultUi, resolver: ContentResolver, uri: Uri) {
    val export = ui.mode == PanelMode.Export
    var chosen by remember { mutableStateOf(emptySet<Int>()) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item { TextButton({ ui.home() }, enabled = !ui.busy) { Text("Cancel and return to vault") } }
        item {
            Text(if (export) "Portable backup" else "Preview backup", style = MaterialTheme.typography.titleLarge)
            Text("Only the exact passphrase opens this backup, even on another device. No recovery if forgotten. Use a trusted keyboard and a unique long phrase (${PASSPHRASE_MIN}–${PASSPHRASE_MAX} characters).")
        }
        if (export) {
            item { Text(if (ui.records.isEmpty()) "No private copies to export." else "Select the copies to include:") }
            items(ui.records.size) { index ->
                val checked = index in chosen
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                    value = checked, enabled = !ui.busy, role = Role.Checkbox,
                    onValueChange = { chosen = if (it) chosen + index else chosen - index }
                ), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Checkbox(checked, onCheckedChange = null, enabled = !ui.busy)
                    Text(ui.records[index].summary())
                }
            }
        }
        item { SecretField("Passphrase", password, !ui.busy) { password = it } }
        if (export) item { SecretField("Repeat passphrase", repeat, !ui.busy) { repeat = it } }
        item {
            val allowed = !ui.busy && passphraseLengthOk(password.length) && password.isNotBlank() &&
                Charsets.UTF_8.newEncoder().canEncode(password) && (!export || (password == repeat && chosen.isNotEmpty()))
            Button({
                val secret = password.toCharArray()
                password = ""
                repeat = ""
                if (export) {
                    val copies = ui.records.filterIndexed { index, _ -> index in chosen }
                    ui.work("Backup not verified. Discard the output and use a new local file.", {
                        try { resolver.writeBackup(uri, VaultBackup.export(copies, secret), ui.lease) }
                        finally { secret.fill('\u0000') }
                    }) { ui.home("Encrypted backup written and read back. Keep the passphrase separately.") }
                } else {
                    ui.work("Could not open backup. Check passphrase, access and file integrity. Nothing restored.", {
                        try { VaultBackup.preview(resolver.readSelected(uri, ARCHIVE_LIMIT, ui.lease), secret) }
                        finally { secret.fill('\u0000') }
                    }) { items ->
                        try { ui.review(items) } catch (_: IllegalArgumentException) { ui.status = CAPACITY }
                    }
                }
            }, enabled = allowed) { Text(if (export) "Encrypt and write ${chosen.size} copies" else "Verify and preview") }
        }
    }
}

@Composable
private fun SecretField(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= PASSPHRASE_MAX) change(it) }, Modifier.fillMaxWidth(),
        enabled = enabled, singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        visualTransformation = PasswordVisualTransformation())
}
