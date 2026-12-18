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

@Composable
private fun preview(vm: ChatModel, entry: Gallery.Entry, sample: Int): Result<Bitmap>? = key(entry.id, sample) {
    // A different entry must never display or export the previous producer's value.
    produceState<Result<Bitmap>?>(null) {
        value = try { Result.success(vm.preview(entry, sample)) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }.value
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
    val scroll = rememberLazyListState()
    LaunchedEffect(vm.keptLatest) {
        if (vm.keptLatest != null && selected == null) scroll.scrollToItem(0)
    }
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 16.dp), state = scroll, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(entries, key = { it.id }) { entry ->
            val thumb = preview(vm, entry, 4)
            Surface(onClick = { selected = entry.id }, enabled = ready, color = Panel,
                modifier = Modifier.size(96.dp), shape = RoundedCornerShape(14.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    val image = thumb?.getOrNull()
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
    val result = preview(vm, entry, 1)
    val image = result?.getOrNull()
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
                else TextButton(onClick = { confirm = true }, enabled = ready && result != null) { Text("Remove") }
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
