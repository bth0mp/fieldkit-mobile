package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.*

internal fun mapBitmap(width: Int, height: Int, rgb: ByteArray): ImageBitmap {
    val pixels = IntArray(width * height) { i ->
        val p = i * 3
        (0xff000000.toInt() or ((rgb[p].toInt() and 255) shl 16) or
            ((rgb[p + 1].toInt() and 255) shl 8) or (rgb[p + 2].toInt() and 255))
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

internal class MapArea(val region: MapsRegion) {
    val image = mapBitmap(region.width, region.height, region.rgb)
}

internal class MapsModel(private val app: Application, private val state: androidx.lifecycle.SavedStateHandle) : AndroidViewModel(app) {
    private val bookFile get() = File(app.noBackupFilesDir, "places.fkj")
    private val photoDir get() = File(app.noBackupFilesDir, "map-photos-v1")
    private val areaFile get() = File(app.noBackupFilesDir, "area.ppm")
    var journal by mutableStateOf<MapJournal?>(null)
        private set
    var area by mutableStateOf<MapArea?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    private var activeImport by mutableStateOf<MapImport?>(null)
    val reading get() = activeImport != null
    private var draft by mutableStateOf(MapDraft(state["name"] ?: "", state["manual"] ?: ""))
    var name: String
        get() = draft.name
        set(value) { draft = draft.copy(name = value); state["name"] = value }
    var manual: String
        get() = draft.point
        set(value) { draft = draft.copy(point = value); state["manual"] = value }
    var origin by mutableStateOf("")
    var photoTarget: MapPlace? = null
    var exportText: String? = null

    private var started = false
    fun open() {
        if (!started) { started = true; load() }
    }

    private fun runTask(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { message = "Canceled"; throw e }
            catch (_: Exception) { message = failure }
            finally { activeImport = null; busy = false }
        }
    }

    fun cancel() {
        if (activeImport?.cancel() == true) activeImport = null
    }

    private fun beginImport() = MapImport { committing ->
        viewModelScope.launch {
            if (activeImport === committing) activeImport = null
        }
    }.also { activeImport = it }

    // The journal file exists and cannot be read. It stays where it is until the user starts a new one.
    var journalDamaged by mutableStateOf(false)
        private set

    private fun setAsideJournals() = bookFile.parentFile?.listFiles { file -> file.name.startsWith(bookFile.name + ".damaged") }.orEmpty()

    fun load() = runTask("Cannot open local files. Retry.") {
        val photos = PhotoStore(photoDir)
        val book = withContext(Dispatchers.IO) {
            runCatching {
                val read = if (bookFile.exists()) bookFile.inputStream().buffered().use { MapJournal.read(it, photos) } else MapJournal()
                // Photos of a journal that was set aside are kept with it.
                if (setAsideJournals().isEmpty()) runCatching { photos.prune() }
                read
            }
        }
        journal = book.getOrNull()
        journalDamaged = book.exceptionOrNull()?.isDamage() == true
        val saved = withContext(Dispatchers.IO) {
            val job = currentCoroutineContext()
            runCatching { if (!areaFile.exists()) null else areaFile.inputStream().use { MapArea(readRegion(it) { job.ensureActive() }) } }
        }
        area = saved.getOrNull()
        message = listOfNotNull(
            if (book.isFailure) "Journal unavailable; not overwritten." else null,
            if (photos.lost > 0) "${photos.lost} photo(s) could not be read and are left out." else null,
            if (saved.isFailure) "Saved map unreadable. Import a valid replacement." else null)
            .joinToString(" ").ifEmpty { null }
    }

    // Only on request: the unreadable journal is renamed, never deleted, and an empty one takes its place.
    fun startNewJournal() {
        if (!journalDamaged || journal != null) return
        runTask("Journal not changed. Check free space and retry.") {
            val kept = withContext(Dispatchers.IO) { bookFile.setAside() }
            journal = MapJournal()
            journalDamaged = false
            message = "The unreadable journal was kept on this phone as ${kept.name}. A new journal has been started."
        }
    }

    fun save(next: MapJournal, added: Boolean = false) = runTask("Journal not saved. Check free space and retry.") {
        persist(next)
        if (added) {
            val remaining = draft.afterSaving(next.places.last())
            name = remaining.name
            manual = remaining.point
        }
    }

    // New photo files first, then the journal, then the files of photos that left it.
    private suspend fun persist(next: MapJournal) {
        val before = journal
        withContext(NonCancellable + Dispatchers.IO) {
            val photos = PhotoStore(photoDir)
            photos.ensure(next.places.mapNotNull { it.photo })
            replaceMapFile(bookFile, write = next::write)
            droppedPhotoKeys(before, next).forEach(photos::delete)
        }
        journal = next
        message = "Saved on this phone"
    }

    fun importArea(uri: Uri) = runTask("Map not replaced. Check local access, FK1 format, dimensions, checksum and free space.") {
        val gate = beginImport()
        area = withContext(Dispatchers.IO) {
            require(uri.scheme == "content")
            val job = currentCoroutineContext()
            gate.checkActive()
            installRegion(areaFile, requireNotNull(app.contentResolver.openInputStream(uri)),
                { job.ensureActive() }, ::MapArea, gate)
        }
        message = "Offline map saved"
    }

    fun copyPhoto(uri: Uri, target: MapPlace) = runTask("Photo not attached. Check local access, format and free space.") {
        val book = requireNotNull(journal)
        val index = book.places.indexOfFirst { it === target }
        require(index >= 0)
        val gate = beginImport()
        val photo = withContext(Dispatchers.IO) {
            val image = app.preview(uri)
            try { MapPhoto(image.width, image.height, image.rgb()) } finally { image.recycle() }
        }
        gate.beginCommit()
        persist(book.update(index, target.copy(photo = photo)))
    }

    fun export(uri: Uri, text: String) = runTask("Export failed. Check the destination for a partial file.") {
        withContext(Dispatchers.IO) {
            require(uri.scheme == "content")
            requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(text.toByteArray()) }
        }
        message = "Journal text exported"
    }
}
