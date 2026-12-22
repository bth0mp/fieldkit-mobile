package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object MapDestination : ActivityResultContracts.CreateDocument("text/plain") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class MapConfirmation(val prompt: String, val proceed: () -> Unit)

@Composable
internal fun ColumnScope.MapsPanel(model: MapsModel, notes: List<Note>?, source: String, close: () -> Unit) {
    LaunchedEffect(model) { model.open() }
    var page by rememberSaveable { mutableStateOf("Places") }
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var confirm by remember { mutableStateOf<MapConfirmation?>(null) }
    val book = model.journal
    val place = book?.places?.getOrNull(selected)
    val ready = !model.busy
    fun back() {
        when {
            selected >= 0 -> selected = -1
            page == "Preview" -> page = "Route"
            else -> close()
        }
    }
    BackHandler { back() }
    fun launchPicker(start: () -> Unit) {
        try { start() } catch (_: RuntimeException) {
            model.message = "Local picker unavailable. Nothing transferred."
            model.exportText = null
            model.photoTarget = null
        }
    }
    val import = rememberLauncherForActivityResult(LocalPhoto) { uri -> if (uri != null) model.importArea(uri) }
    val photo = rememberLauncherForActivityResult(LocalPhoto) { uri ->
        val target = model.photoTarget
        model.photoTarget = null
        if (uri != null) {
            if (target == null) model.message = "Selection expired. Pick the photo again."
            else model.copyPhoto(uri, target)
        }
    }
    val export = rememberLauncherForActivityResult(MapDestination) { uri ->
        val preview = model.exportText
        model.exportText = null
        if (uri != null) {
            if (preview == null) model.message = "Preview expired. No data written."
            else model.export(uri, preview)
        }
    }
    confirm?.let { request ->
        AlertDialog(onDismissRequest = { confirm = null }, text = { Text(request.prompt) },
            confirmButton = { TextButton(enabled = ready, onClick = { confirm = null; request.proceed() }) { Text("Confirm") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
    Row {
        Action(Mark.Back, "Back", act = ::back)
        Text("Maps and waypoints", style = MaterialTheme.typography.titleLarge)
    }
    if (place == null && page != "Preview") Row(Modifier.fillMaxWidth()) {
        listOf("Places", "Map", "Route").forEach { tab ->
            TextButton(onClick = { page = tab; selected = -1 }, Modifier.weight(1f)) {
                Text(tab, color = if (page == tab) Violet else Quiet)
            }
        }
    }
    if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (model.reading) TextButton(onClick = model::cancel) { Text("Cancel import") }
    model.message?.let { message ->
        TextButton(onClick = { model.message = null }) { Text(message, maxLines = 3) }
    }
    key(page, selected) {
        val gps = rememberGpsReading()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                page == "Map" -> item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Offline reference only · not live")
                        Text("Choose a local FK1 PPM you have permission to use. No online tiles.")
                        OutlinedButton(enabled = ready, onClick = {
                            confirm = MapConfirmation("Import one area? A valid file replaces the current local map.") {
                                launchPicker { import.launch(arrayOf("*/*")) }
                            }
                        }) { Text("Import offline area") }
                        model.area?.let { AreaViewer(it, book?.places.orEmpty()) } ?: Text("No map · coverage unavailable")
                    }
                }
                book == null -> if (ready) item {
                    Button(onClick = model::load) { Text("Retry journal") }
                    // Never moved without being asked: a later build may be able to read it.
                    if (model.journalDamaged) {
                        Text("The journal file cannot be read. You can keep it under another name and start a new journal.", color = Quiet)
                        OutlinedButton(onClick = {
                            confirm = MapConfirmation("Start a new, empty journal? The unreadable file stays on this phone " +
                                "under another name. Its places will not be shown.", model::startNewJournal)
                        }) { Text("Start a new journal") }
                    }
                }
                place != null -> {
                    item {
                        Text(place.name, style = MaterialTheme.typography.titleLarge)
                        PlaceStamp(place)
                        Button(enabled = ready && book.route.size < MAX_PLACES, onClick = {
                            model.save(book.copy(route = book.route + selected))
                        }) { Text("Append stop to route (${book.route.size}/$MAX_PLACES)") }
                        OutlinedButton(enabled = ready, onClick = {
                            confirm = MapConfirmation("Delete this waypoint, its stops, links and saved photo copy? Originals stay untouched.") {
                                model.save(book.remove(selected)); selected = -1
                            }
                        }) { Text("Delete waypoint") }
                        place.photo?.let { image ->
                            val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, image) {
                                value = withContext(Dispatchers.Default) { mapBitmap(image.width, image.height, image.rgb) }
                            }
                            bitmap?.let { Image(it, "Local photo copy", Modifier.fillMaxWidth().heightIn(max = 220.dp)) }
                            TextButton(enabled = ready, onClick = {
                                confirm = MapConfirmation("Remove the saved copy only?") { model.save(book.update(selected, place.copy(photo = null))) }
                            }) { Text("Remove photo copy") }
                        }
                        val full = place.photo == null && book.places.count { it.photo != null } >= MAX_MAP_PHOTOS
                        OutlinedButton(enabled = ready && !full, onClick = {
                            confirm = MapConfirmation("Save one reduced photo copy here, replacing any previous copy? Pixels may reveal location.") {
                                model.photoTarget = place
                                launchPicker { photo.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
                            }
                        }) { Text(if (full) "Photo limit reached ($MAX_MAP_PHOTOS)" else "Choose photo copy") }
                        Text("Link a place · ${place.notes.size} notes linked", style = MaterialTheme.typography.titleMedium)
                        Text("Links follow saved edits. Originals are never changed.", color = Quiet)
                        notesHint(notes)?.let { Text(it) }
                    }
                    val byId = notes.orEmpty().associateBy { it.id }
                    items((place.notes + byId.keys).distinct()) { id ->
                        val linked = id in place.notes
                        val note = byId[id]
                        Text("#$id · ${note?.text?.take(500) ?: "Note unavailable"}", maxLines = 5)
                        TextButton(enabled = canChangeNoteLink(ready, notes, linked, place.notes.size), onClick = {
                            val ids = if (linked) place.notes - id else place.notes + id
                            model.save(book.update(selected, place.copy(notes = ids)))
                        }) { Text(if (linked) "Unlink note #$id" else "Link note #$id") }
                    }
                }
                page == "Route" -> {
                    item {
                        Text("Ordered stops · straight-line legs only. No safe route guidance or emergency dispatch.")
                        if (book.route.isEmpty()) Text("Open a saved place and append a stop.")
                        else Button(enabled = ready, onClick = { page = "Preview" }) { Text("Preview redacted export") }
                    }
                    itemsIndexed(book.route) { i, id ->
                        val stop = book.places[id]
                        Text("${i + 1}. ${stop.name} · ${stop.point}")
                        book.leg(i)?.let { Text("Leg: ${it.distanceLabel} · ${it.bearingLabel}", color = Violet) }
                        Row {
                            TextButton(enabled = ready && i > 0, onClick = { model.save(book.move(i, i - 1)) }) { Text("Up") }
                            TextButton(enabled = ready && i < book.route.lastIndex, onClick = { model.save(book.move(i, i + 1)) }) { Text("Down") }
                            TextButton(enabled = ready, onClick = {
                                confirm = MapConfirmation("Remove stop ${i + 1} from the route only?") {
                                    model.save(book.copy(route = book.route.toMutableList().apply { removeAt(i) }))
                                }
                            }) { Text("Remove") }
                        }
                    }
                }
                page == "Preview" -> item {
                    var precise by remember { mutableStateOf(false) }
                    val text = book.export(precise)
                    Text("Text preview · order and counts only by default. Never includes names, notes, images or timestamps.")
                    FilterChip(selected = precise, onClick = { precise = !precise }, label = { Text("Include exact coordinates") })
                    Text(text)
                    Button(enabled = ready, onClick = {
                        val scope = if (precise) "including exact coordinates" else "without coordinates"
                        confirm = MapConfirmation("Export this preview $scope to a local file outside Fieldkit?") {
                            model.exportText = text
                            precise = false
                            launchPicker { export.launch("field-journal.txt") }
                        }
                    }) { Text("Save text file") }
                }
                else -> {
                    item {
                        if (source == "Notes") Text("Link a place · choose a saved waypoint, then a note.")
                        Text("Saved places (${book.places.size}/$MAX_PLACES) · not live")
                        if (model.area == null) Text("No map loaded. Manual measurements work offline.", color = Quiet)
                        PlaceEntry(model, book, gps)
                    }
                    itemsIndexed(book.places) { index, saved ->
                        Surface(onClick = { selected = index }, enabled = ready, color = Panel, shape = MaterialTheme.shapes.large) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(saved.name, style = MaterialTheme.typography.titleMedium)
                                PlaceStamp(saved)
                                DistanceInput(model.origin, saved.point).measure()?.let { Text("${it.distanceLabel} · ${it.bearingLabel}", color = Violet) }
                                Text("Open · notes (${saved.notes.size}), photo and route", color = Violet)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceStamp(place: MapPlace) {
    Text("${place.point}\n${mapTimestamp(place.time)} · ${place.sourceLabel}", color = Quiet)
}

@Composable
private fun PlaceEntry(model: MapsModel, book: MapJournal, gps: GpsReading) {
    val ready = !model.busy
    val canAdd = model.name.isNotBlank() && book.places.size < MAX_PLACES
    fun add(point: String, time: Long, accuracy: Float?, approximate: Boolean = false) {
        val place = MapPlace(model.name.trim(), point.trim(), time, accuracy, approximate = approximate)
        model.save(book.copy(places = book.places + place), added = true)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(model.name, { if (it.length <= 80) model.name = it }, Modifier.fillMaxWidth(),
            enabled = ready, singleLine = true, label = { Text("Waypoint name") })
        CoordinateField("Manual latitude, longitude", model.manual, ready) { model.manual = it }
        Button(enabled = ready && canAdd && validPoint(model.manual), onClick = {
            add(model.manual, System.currentTimeMillis(), null)
        }) { Text("Save manual waypoint") }
        Text("Optional: foreground GPS for up to ${GPS_WAIT_MS / 1000} seconds. No tracking.", color = Quiet)
        MapsLocation(gps, ready, canAdd) { point, time, accuracy, approximate -> add(point, time, accuracy, approximate) }
        HorizontalDivider()
        Text("Distance from a manual point · true bearings, not magnetic compass readings. No sensor needed.")
        CoordinateField("From latitude, longitude", model.origin, true) { model.origin = it }
    }
}

@Composable
private fun CoordinateField(label: String, value: String, enabled: Boolean, update: (String) -> Unit) {
    val invalid = value.isNotEmpty() && !validPoint(value)
    OutlinedTextField(value, { if (it.length <= POINT_LIMIT) update(it) }, Modifier.fillMaxWidth(), singleLine = true,
        enabled = enabled, isError = invalid, label = { Text(label) }, supportingText = {
            Text(if (invalid) "Use decimal degrees: ±90, ±180. Up to 10 decimals." else "Example: 45.1,-122.5")
        })
}
