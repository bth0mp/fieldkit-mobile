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
        OutlinedTextField(vm.description, { vm.description = it.take(360) }, Modifier.fillMaxWidth(),
            placeholder = { Text("Describe an image…") }, readOnly = vm.rendering, minLines = 3, maxLines = 5,
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Rule), shape = RoundedCornerShape(18.dp))
        Button(onClick = { focus.clearFocus(); vm.createPicture() }, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = vm.pictureReady && !vm.busy && ready && vm.downloading == null && vm.description.isNotBlank()) {
            Text(if (vm.rendering) "Creating on this phone…" else "Generate image")
        }
        if (vm.rendering || vm.imageWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("384 × 384  ·  Runs locally and can take a few minutes. Generating replaces the latest image. Keep it first if you want it in your gallery.",
            color = Quiet, fontSize = 14.sp)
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
