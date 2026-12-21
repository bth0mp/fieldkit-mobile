package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.util.UUID

internal const val MAX_PLACES = 100
internal const val MAX_MAP_PHOTOS = 8

internal fun freshMapFix(sampleMs: Long, elapsedMs: Long) =
    sampleMs > 0 && sampleMs <= elapsedMs && elapsedMs - sampleMs <= 30_000

private val photoKey = Regex("[0-9a-f-]{36}")

// The key names the photo's own file, so a photo is never rewritten when the journal changes.
internal class MapPhoto(val width: Int, val height: Int, val rgb: ByteArray, val key: String = UUID.randomUUID().toString()) {
    init {
        require(width in 1..512 && height in 1..512 && rgb.size == width * height * 3)
        require(photoKey.matches(key))
    }
}

internal data class MapDraft(val name: String = "", val point: String = "") {
    fun afterSaving(saved: MapPlace): MapDraft = when {
        saved.name != name.trim() -> this
        saved.accuracy != null && point.isNotEmpty() -> this
        saved.accuracy == null && saved.point != point.trim() -> this
        else -> MapDraft()
    }
}

// `approximate`: the reading was taken with approximate location access only, so Android had moved it.
internal data class MapPlace(
    val name: String, val point: String, val time: Long, val accuracy: Float? = null,
    val notes: List<Long> = emptyList(), val photo: MapPhoto? = null, val approximate: Boolean = false
) {
    init {
        require(name.isNotBlank() && name.length <= 80 && validPoint(point))
        require(accuracy == null || (accuracy.isFinite() && accuracy >= 0))
        require(!approximate || accuracy != null)
        require(notes.size <= 100 && notes.distinct() == notes && notes.all { it > 0 })
    }

    val sourceLabel get() = when {
        accuracy == null -> "Manual · accuracy unknown"
        approximate -> "Saved approximate position ±$accuracy m"
        else -> "Saved GPS snapshot ±$accuracy m"
    }
}

internal fun MapJournal.photoKeys() = places.mapNotNull { it.photo?.key }

// Photos whose key left the journal. Their files are deleted only after the new journal is saved.
internal fun droppedPhotoKeys(before: MapJournal?, after: MapJournal) =
    before?.photoKeys().orEmpty() - after.photoKeys().toSet()

internal data class MapJournal(val places: List<MapPlace> = emptyList(), val route: List<Int> = emptyList()) {
    init {
        require(places.size <= MAX_PLACES && places.count { it.photo != null } <= MAX_MAP_PHOTOS)
        require(route.size <= MAX_PLACES && route.all { it in places.indices })
    }

    fun leg(index: Int): FieldDistance? = if (index == 0) null else
        DistanceInput(places[route[index - 1]].point, places[route[index]].point).measure()

    fun move(from: Int, to: Int) = copy(route = route.toMutableList().apply { add(to, removeAt(from)) })
    fun update(index: Int, place: MapPlace) = copy(places = places.toMutableList().apply { set(index, place) })
    fun remove(index: Int) = MapJournal(places.toMutableList().apply { removeAt(index) },
        route.filterNot { it == index }.map { if (it > index) it - 1 else it })

    // Never serialize user text, note IDs, image data or inferred distances into the public document.
    fun export(coordinates: Boolean = false) = buildString {
        appendLine("Field journal")
        route.forEachIndexed { i, id ->
            val place = places[id]
            append("Stop ${i + 1}: ${place.notes.size} notes, ${if (place.photo == null) 0 else 1} photo")
            if (coordinates) append(" · ${place.point}")
            appendLine()
        }
    }

    // The journal holds photo keys only. The pixels are in the photo files, see PhotoStore.
    fun write(out: OutputStream) = with(DataOutputStream(out)) {
        writeUTF("FK journal 2")
        writeByte(places.size)
        for (place in places) {
            writeUTF(place.name); writeUTF(place.point); writeLong(place.time)
            writeBoolean(place.accuracy != null)
            place.accuracy?.let(::writeFloat)
            writeBoolean(place.approximate)
            writeByte(place.notes.size)
            place.notes.forEach(::writeLong)
            writeBoolean(place.photo != null)
            place.photo?.let { writeUTF(it.key) }
        }
        writeByte(route.size)
        route.forEach(::writeByte)
    }

    companion object {
        // Version 1 stored each photo inside the journal and had no approximate mark. It still loads and
        // is saved as version 2.
        fun read(input: InputStream, photos: PhotoStore? = null): MapJournal = with(DataInputStream(input)) {
            val version = when (readUTF()) {
                "FK journal 1" -> 1
                "FK journal 2" -> 2
                else -> throw IllegalArgumentException("Not a field journal.")
            }
            var inline = 0
            fun count() = readUnsignedByte().also { require(it <= 100) }
            val places = List(count()) {
                val name = readUTF()
                val point = readUTF()
                val time = readLong()
                val accuracy = if (readBoolean()) readFloat() else null
                val approximate = version >= 2 && readBoolean()
                val notes = List(count()) { readLong() }
                val photo = if (!readBoolean()) null else if (version == 1) {
                    val w = readInt()
                    val h = readInt()
                    require(++inline <= MAX_MAP_PHOTOS && w in 1..512 && h in 1..512)
                    MapPhoto(w, h, ByteArray(w * h * 3).also { readFully(it) })
                } else readUTF().let { photos?.read(it) }
                MapPlace(name, point, time, accuracy, notes, photo, approximate)
            }
            val route = List(count()) { readUnsignedByte() }
            require(read() == -1)
            MapJournal(places, route)
        }
    }
}

// One file per photo, named by its key. A file is written once and never edited.
internal class PhotoStore(private val dir: File) {
    var lost = 0
        private set
    // Every photo the journal read through this store names, readable or not.
    private val named = HashSet<String>()

    fun file(key: String): File {
        require(photoKey.matches(key))
        return File(dir, "$key.photo")
    }

    // Returns how many photos were written. A photo that already has its file is skipped.
    fun ensure(photos: List<MapPhoto>): Int {
        var written = 0
        for (photo in photos) {
            val target = file(photo.key)
            if (target.exists()) continue
            dir.mkdirs()
            replaceMapFile(target) { out ->
                with(DataOutputStream(out)) { writeInt(photo.width); writeInt(photo.height); write(photo.rgb) }
            }
            written++
        }
        return written
    }

    // A missing or unreadable photo leaves its place without a photo. It is counted in lost.
    fun read(key: String): MapPhoto? = try {
        named += key
        file(key).inputStream().buffered().use { input ->
            with(DataInputStream(input)) {
                val w = readInt()
                val h = readInt()
                require(w in 1..512 && h in 1..512)
                MapPhoto(w, h, ByteArray(w * h * 3).also { readFully(it) }, key)
            }
        }
    } catch (_: Exception) {
        lost++
        null
    }

    fun delete(key: String) { file(key).delete() }

    // Call after the journal was read through this store. Removes photo files the journal does not name
    // and unfinished writes: what a save leaves when it stops between the photo and the journal.
    // Returns how many files were removed.
    fun prune(): Int = dir.listFiles().orEmpty().count { file ->
        val stale = file.name.endsWith(".pending") ||
            (file.name.endsWith(".photo") && file.name.removeSuffix(".photo") !in named)
        stale && file.delete()
    }
}

// Same-directory atomic rename: failed writes never truncate the last usable copy.
internal fun replaceMapFile(target: File, beforeCommit: () -> Unit = {}, write: (OutputStream) -> Unit) {
    val pending = File(target.parentFile, target.name + ".pending")
    try {
        FileOutputStream(pending).use { file ->
            val output = file.buffered()
            write(output)
            output.flush()
            file.fd.sync()
        }
        beforeCommit()
        Files.move(pending.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    } finally { pending.delete() }
}
