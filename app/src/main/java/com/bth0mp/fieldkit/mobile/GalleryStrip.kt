package com.bth0mp.fieldkit.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.util.Date

internal fun decodeGalleryImage(bytes: ByteArray, sample: Int): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outMimeType == "image/png" && options.outWidth == 384 && options.outHeight == 384)
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
}

internal class GalleryPreview(val source: GallerySource, val image: Bitmap)

@Composable
private fun <T> preview(source: Any, variant: Any, load: suspend () -> T): Result<T>? = key(source, variant) {
    // Never display or save a previous entry or effect while the next one loads.
    produceState<Result<T>?>(null) {
        value = try { Result.success(load()) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
        catch (e: OutOfMemoryError) { Result.failure(e) }
    }.value
}

@Composable
private fun PhotoPicker(vm: ChatModel, ready: Boolean) {
    var picked by remember { mutableStateOf<android.net.Uri?>(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(LocalPhoto) { picked = it }
    Text("Local JPEG, PNG or WebP · Up to 12 MB · No model needed · 384 × 384 square copy up to 1 MiB", color = Quiet)
    OutlinedButton(enabled = ready && picked == null && vm.kept.size < Gallery.LIMIT,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
            try { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
            catch (_: RuntimeException) { vm.error = "Couldn’t open the photo picker." }
        }) { Text("Edit a local photo") }
    val uri = picked ?: return
    val result = preview(uri, Unit) { vm.loadPhoto(uri) }
    val photo = result?.getOrNull()
    if (photo == null) {
        AlertDialog(onDismissRequest = { picked = null }, containerColor = Panel,
            text = { Text(if (result == null) "Reading photo…" else "Couldn’t open this photo. Try a smaller local file.") },
            confirmButton = { TextButton(onClick = { picked = null }) { Text(if (result == null) "Cancel" else "Close") } })
    } else {
        EditImage(vm, photo, ready, imported = true, cancel = { picked = null }) { image ->
            if (picked == uri) {
                picked = null
                vm.keepPhoto(image)
            }
        }
    }
}

@Composable
private fun EditImage(vm: ChatModel, original: Bitmap, ready: Boolean, imported: Boolean, cancel: () -> Unit, save: (Bitmap) -> Unit) {
    var effect by remember(original) { mutableStateOf(if (imported) null else GalleryEffect.Silver) }
    var anchor by remember(original) { mutableStateOf(PhotoAnchor.Center) }
    val chosen = effect
    val crop = anchor
    val result = preview(original, crop to chosen) { vm.editPreview(original, crop, chosen) }
    val edit = result?.getOrNull()
    val full = vm.kept.size >= Gallery.LIMIT
    AlertDialog(onDismissRequest = cancel, containerColor = Panel,
        title = { Text("Edit a copy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Original")
                        Image(original.asImageBitmap(), "Original image", Modifier.fillMaxWidth().aspectRatio(1f))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Preview")
                        when {
                            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            edit == null -> Text("Preview unavailable.")
                            else -> Image(edit.asImageBitmap(), chosen?.label ?: "Square crop", Modifier.fillMaxWidth().aspectRatio(1f))
                        }
                    }
                }
                if (imported) {
                    Text("384 × 384 · White background · Original file stays unchanged")
                    if (original.width != original.height) {
                        val wide = original.width > original.height
                        Text("Square crop")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            PhotoAnchor.entries.forEach { position ->
                                val label = when (position) {
                                    PhotoAnchor.Start -> if (wide) "Left" else "Top"
                                    PhotoAnchor.Center -> "Center"
                                    PhotoAnchor.End -> if (wide) "Right" else "Bottom"
                                }
                                FilterChip(selected = crop == position, onClick = { anchor = position },
                                    label = { Text(label) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp))
                            }
                        }
                    }
                    FilterChip(selected = chosen == null, onClick = { effect = null },
                        label = { Text("No effect") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
                }
                GalleryEffect.entries.forEach { option ->
                    FilterChip(selected = chosen == option, onClick = { effect = option },
                        label = { Text(option.label) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
                }
                Text(if (full) "Gallery full. Make room before saving." else "Only the new copy will be added to your gallery.")
            }
        },
        confirmButton = {
            Button(enabled = ready && !full && edit != null, onClick = { if (chosen == effect && crop == anchor) edit?.let(save) }) {
                Text("Keep edited copy")
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}

@Composable
internal fun GalleryStrip(vm: ChatModel, ready: Boolean, export: (Bitmap) -> Unit) {
    val entries = vm.kept
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    Text("Gallery  ·  ${entries.size} of ${Gallery.LIMIT}", style = MaterialTheme.typography.titleMedium)
    Text(when {
        entries.size >= Gallery.LIMIT -> "Gallery full. Remove an image to make room."
        entries.isEmpty() -> "Images you keep here are private to this app."
        else -> "Private to this app. Tap an image to open it."
    }, color = Quiet)
    PhotoPicker(vm, ready)
    val scroll = rememberLazyListState()
    LaunchedEffect(entries.firstOrNull()) {
        if (entries.isNotEmpty() && selected == null) scroll.scrollToItem(0)
    }
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 16.dp), state = scroll, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(entries, key = { it.id }) { entry ->
            val thumb = preview(entry, 4) { vm.preview(entry, 4) }
            Surface(onClick = { selected = entry.id }, enabled = ready, color = Panel,
                modifier = Modifier.size(96.dp), shape = RoundedCornerShape(14.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    val image = thumb?.getOrNull()?.image
                    when {
                        thumb == null -> CircularProgressIndicator(Modifier.size(24.dp))
                        image == null -> Text("Unavailable", style = MaterialTheme.typography.labelSmall)
                        else -> Image(image.asImageBitmap(), "Open image kept ${DateFormat.getDateTimeInstance().format(Date(entry.time))}", Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
    val entry = entries.firstOrNull { it.id == selected } ?: return
    val result = preview(entry, 1) { vm.preview(entry, 1) }
    val original = result?.getOrNull()
    val image = original?.image
    var editing by remember(entry.id) { mutableStateOf(false) }
    if (editing && original != null) {
        EditImage(vm, original.image, ready, imported = false, cancel = { editing = false }) { edit ->
            if (editing && selected == entry.id) {
                selected = null
                vm.keepEdit(GalleryPreview(original.source, edit))
            }
        }
        return
    }
    var confirm by remember(entry.id) { mutableStateOf(false) }
    fun dismiss() { if (confirm) confirm = false else selected = null }
    AlertDialog(onDismissRequest = ::dismiss, containerColor = Panel,
        title = { Text(if (confirm) "Remove from gallery?" else "Kept image") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    image == null -> Text("Couldn’t open this image.")
                    else -> Image(image.asImageBitmap(), "Selected gallery image", Modifier.fillMaxWidth().aspectRatio(1f))
                }
                Text(DateFormat.getDateTimeInstance().format(Date(entry.time)), color = Quiet)
                if (confirm) Text("This permanently removes this gallery copy. The latest image and exported copies won’t change.")
                else {
                    if (image != null) {
                        Text("Local color effects · 384 × 384 · No model needed · Up to 1 MiB per copy", color = Quiet)
                        OutlinedButton(onClick = { editing = true }, enabled = ready,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Edit a copy") }
                    }
                    TextButton(onClick = { confirm = true }, enabled = ready && result != null) { Text("Remove") }
                }
            }
        },
        confirmButton = {
            if (confirm) Button(enabled = ready, onClick = {
                selected = null
                vm.removeKept(entry)
            }) { Text("Remove") }
            else Button(enabled = ready && image != null, onClick = { image?.let(export) }) { Text("Save a copy") }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text(if (confirm) "Cancel" else "Close") } })
}
