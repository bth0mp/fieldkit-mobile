package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.*

@Composable
fun ColumnScope.Images(vm: ChatModel, back: () -> Unit, models: () -> Unit) {
    var request by rememberSaveable { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        vm.export(request, uri)
        request = null
    }
    val ready = !vm.rendering && !vm.imageWorking && request == null
    fun export(image: android.graphics.Bitmap) {
        if (request != null || vm.imageWorking || vm.rendering) return
        request = vm.beginExport(image)
        try { save.launch("image.png") }
        catch (_: RuntimeException) {
            vm.export(request, null)
            request = null
            vm.error = "Couldn’t open the document picker."
        }
    }
    val focus = LocalFocusManager.current
    Heading("Images") { Action(Mark.Close, "Close images", act = back) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(onClick = models, shape = RoundedCornerShape(16.dp), color = Panel) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Mark.Photo, Violet)
                Text(if (vm.pictureReady) pictureModel.name else "Get image model  ·  ${pictureModel.label}", Modifier.weight(1f).padding(start = 10.dp), fontSize = 15.sp)
                Glyph(Mark.Down, Quiet, 18)
            }
        }
        var menu by remember { mutableStateOf(false) }
        var overflow by remember { mutableStateOf(false) }
        val style = vm.imageStyle
        val preview = style.preview(vm.description)
        val fit = vm.fit(pictureModel)
        OutlinedTextField(vm.description, {
            overflow = it.length > HomeMode.Image.limit
            if (!overflow) vm.description = it
        }, Modifier.fillMaxWidth(),
            placeholder = { Text("Describe an image…") }, readOnly = vm.rendering, minLines = 3, maxLines = 5,
            supportingText = { Text(if (overflow) "Edit not applied. Limit: ${HomeMode.Image.limit}." else
                "${vm.description.trim().length} / ${style.room} with this style") },
            isError = overflow || (preview == null && vm.description.isNotBlank()),
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule), shape = RoundedCornerShape(18.dp))
        if (overflow) TextButton({ overflow = false }) { Text("Use unchanged description") }
        Box {
            OutlinedButton({ focus.clearFocus(); menu = true }, enabled = !vm.rendering,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Style: ${style.label}")
                Glyph(Mark.Down, Violet, 18)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ImageStyle.entries.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = {
                        if (!vm.rendering) vm.imageStyle = option
                        menu = false
                    })
                }
            }
        }
        if (preview != null) {
            Text("Local prompt · ${preview.length} / ${HomeMode.Image.limit}", color = Violet)
            Text(preview)
        } else if (vm.description.isNotBlank()) {
            Text(if (vm.description.trim().length > style.room) "Shorten the description or choose No style. Nothing was cut."
                else "Remove invalid characters from the description.", color = MaterialTheme.colorScheme.error)
        }
        Text("${fit.status} · 384 × 384 · Four CPU steps may take minutes. Keep the latest image first or a new result will replace it.",
            color = Quiet, fontSize = 14.sp)
        if (!fit.allowed) OutlinedButton(vm::refresh) { Text("Check again") }
        val render = vm.imageRender
        if (render == null) {
            Button(onClick = { focus.clearFocus(); preview?.let(vm::createPicture) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                enabled = vm.pictureReady && vm.engineIdle && ready && fit.allowed && preview != null && !overflow) {
                Text("Generate image")
            }
        } else when (render.phase) {
            RenderPhase.Drawing -> {
                Text("Creating locally. Discard prevents saving but won’t stop the CPU work.")
                OutlinedButton(render::discard, modifier = Modifier.fillMaxWidth()) { Text("Discard this result") }
            }
            RenderPhase.Discarding -> Text("Result won’t be saved. Waiting for the engine to finish…")
            RenderPhase.Saving -> Text("Saving image…")
        }
        if (vm.rendering || vm.imageWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
        vm.bitmap?.let { image ->
            Image(image.asImageBitmap(), "Latest generated image", Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
            Button(onClick = { vm.keepLatest(image) }, modifier = Modifier.fillMaxWidth(),
                enabled = ready && vm.keptLatest == null && vm.kept.size < Gallery.LIMIT) {
                Text(if (vm.keptLatest == null) "Keep in gallery" else "Kept in gallery")
            }
            OutlinedButton(onClick = { export(image) }, enabled = ready, modifier = Modifier.fillMaxWidth()) { Text("Save a copy") }
        }
        GalleryStrip(vm, ready, ::export)
    }
}
