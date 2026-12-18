package com.bth0mp.fieldkit.mobile

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.*

@Composable
fun ColumnScope.Images(vm: ChatModel, back: () -> Unit, models: () -> Unit) {
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { it?.let(vm::export) }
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
            enabled = vm.pictureReady && !vm.busy && !vm.rendering && vm.downloading == null && vm.description.isNotBlank()) {
            Text(if (vm.rendering) "Creating on this phone…" else "Generate image")
        }
        if (vm.rendering) LinearProgressIndicator(Modifier.fillMaxWidth())
        vm.bitmap?.let { image ->
            Image(image.asImageBitmap(), "Latest generated image", Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(18.dp)))
            OutlinedButton(onClick = { save.launch("image.png") }, modifier = Modifier.fillMaxWidth()) { Text("Save a copy") }
        }
        Text("384 × 384  ·  Runs locally and can take a few minutes. Only the latest image is kept here. Save a copy before generating another.",
            Modifier.padding(bottom = 16.dp), color = Quiet, fontSize = 14.sp)
    }
}
