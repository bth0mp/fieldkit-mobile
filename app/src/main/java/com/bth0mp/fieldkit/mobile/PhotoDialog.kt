package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.ByteArrayInputStream
import kotlinx.coroutines.*

private object LocalPhoto : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private suspend fun Context.preview(uri: Uri): Bitmap {
    require(uri.scheme == "content")
    val data = ByteArray(12_000_000)
    var n = 0
    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
        while (n < data.size) {
            currentCoroutineContext().ensureActive()
            val count = input.read(data, n, minOf(65536, data.size - n))
            if (count < 0) break
            require(count > 0)
            n += count
        }
        if (n == data.size) require(input.read() == -1)
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, n, options)
    require(options.outMimeType in listOf("image/jpeg", "image/png", "image/webp"))
    options.inSampleSize = photoSample(options.outWidth, options.outHeight)
    options.inJustDecodeBounds = false
    val orientation = ExifInterface(ByteArrayInputStream(data, 0, n))
        .getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    currentCoroutineContext().ensureActive()
    val original = requireNotNull(BitmapFactory.decodeByteArray(data, 0, n, options))
    val (width, height) = photoSize(original.width, original.height)
    val sampled = original.scale(width, height, filter = true)
    val transform = Matrix().apply {
        when (orientation) {
            3, 4 -> setRotate(180f)
            5, 6 -> setRotate(90f)
            7, 8 -> setRotate(-90f)
        }
        if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
    }
    val oriented = Bitmap.createBitmap(sampled, 0, 0, width, height, transform, false)
    // Flatten alpha once so the model sees exactly what the preview displays.
    return createBitmap(oriented.width, oriented.height).also {
        Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(oriented, 0f, 0f, null) }
    }
}

internal fun Bitmap.rgb(): ByteArray {
    require(width in 1..512 && height in 1..512)
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return ByteArray(pixels.size * 3).also { bytes ->
        pixels.forEachIndexed { i, pixel ->
            bytes[i * 3] = (pixel shr 16).toByte()
            bytes[i * 3 + 1] = (pixel shr 8).toByte()
            bytes[i * 3 + 2] = pixel.toByte()
        }
    }
}

@Composable
internal fun PhotoDialog(vm: ChatModel, dismiss: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var task by remember { mutableStateOf<Job?>(null) }
    fun close() { task?.cancel(); dismiss() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && task != null) close()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); task?.cancel() }
    }
    val picker = rememberLauncherForActivityResult(LocalPhoto) { uri ->
        if (uri != null && task == null) {
            answer = ""
            preview = null
            message = "Reading photo…"
            task = scope.launch {
                try {
                    preview = withContext(Dispatchers.IO) { context.preview(uri) }
                    message = ""
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Can’t read that photo. Try a smaller local JPEG, PNG or WebP." }
                finally { task = null }
            }
        }
    }
    fun ask() {
        val photo = preview ?: return
        if (task != null || !vm.engineIdle || lifecycle.currentState != Lifecycle.State.RESUMED) return
        answer = ""
        focus.clearFocus()
        message = "Checking model and reading the image…"
        task = scope.launch {
            try {
                answer = vm.askPhoto(photo, question)
                message = ""
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { message = "Vision isn’t available on this phone." }
            catch (_: Exception) { message = "Couldn’t answer. Check free RAM or reinstall SmolVLM under Models → Image." }
            finally { task = null }
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(answer) { if (answer.isNotEmpty()) scroll.scrollTo(0) }
    val ready = visionReady(vm.savedHashes)
    AlertDialog(onDismissRequest = ::close, title = { Text("Ask about a photo") }, text = {
        Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("SmolVLM · Offline · Not saved to chat", color = Violet)
            if (!ready) Text("Download SmolVLM under Models → Image (${vm.capacity.visionLabel(vm.savedHashes)}). Then choose a photo from your phone.")
            else {
                if (answer.isNotEmpty()) SelectionContainer { Text(answer) }
                Text("Best for simple questions in English. It can miss details or invent them. Check the photo yourself.")
                preview?.let { Image(it.asImageBitmap(), "Selected photo", Modifier.fillMaxWidth().height(148.dp)) }
                OutlinedButton({
                    try { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
                    catch (_: Exception) { message = "No local photo picker available." }
                }, enabled = task == null) { Text(if (preview == null) "Choose photo · up to 12 MB" else "Change photo") }
                OutlinedTextField(question, {
                    if (it.length <= 360) { question = it; answer = ""; message = "" }
                }, Modifier.fillMaxWidth(), enabled = task == null, label = { Text("Question") },
                    placeholder = { Text("What’s in the foreground?") }, maxLines = 4,
                    supportingText = { Text("${question.length} / 360") })
                if (task != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message)
            }
        }
    }, confirmButton = {
        if (!ready) TextButton({ vm.models = ModelTab.Image; close() }) { Text("Open Models") }
        else Button(::ask, enabled = preview != null && question.isNotBlank() && task == null && vm.engineIdle) { Text("Ask") }
    }, dismissButton = { TextButton(::close) { Text(if (task == null) "Close" else "Cancel") } })
}
