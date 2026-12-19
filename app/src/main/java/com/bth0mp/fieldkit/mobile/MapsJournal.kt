package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*

internal const val MAX_PLACES = 100
internal const val MAX_MAP_PHOTOS = 8

internal fun freshMapFix(sampleMs: Long, elapsedMs: Long) =
    sampleMs > 0 && sampleMs <= elapsedMs && elapsedMs - sampleMs <= 30_000

internal class MapPhoto(val width: Int, val height: Int, val rgb: ByteArray) {
    init { require(width in 1..512 && height in 1..512 && rgb.size == width * height * 3) }
}

internal data class MapDraft(val name: String = "", val point: String = "") {
    fun afterSaving(saved: MapPlace): MapDraft = when {
        saved.name != name.trim() -> this
        saved.accuracy != null && point.isNotEmpty() -> this
        saved.accuracy == null && saved.point != point.trim() -> this
        else -> MapDraft()
    }
}

internal data class MapPlace(
    val name: String, val point: String, val time: Long, val accuracy: Float? = null,
    val notes: List<Long> = emptyList(), val photo: MapPhoto? = null
) {
    init {
        require(name.isNotBlank() && name.length <= 80 && validPoint(point))
        require(accuracy == null || (accuracy.isFinite() && accuracy >= 0))
        require(notes.size <= 100 && notes.distinct() == notes && notes.all { it > 0 })
    }
}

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

    fun write(out: OutputStream) = with(DataOutputStream(out)) {
        writeUTF("FK journal 1")
        writeByte(places.size)
        for (place in places) {
            writeUTF(place.name); writeUTF(place.point); writeLong(place.time)
            writeBoolean(place.accuracy != null)
            place.accuracy?.let(::writeFloat)
            writeByte(place.notes.size)
            place.notes.forEach(::writeLong)
            writeBoolean(place.photo != null)
            place.photo?.let { writeInt(it.width); writeInt(it.height); write(it.rgb) }
        }
        writeByte(route.size)
        route.forEach(::writeByte)
    }

    companion object {
        fun read(input: InputStream): MapJournal = with(DataInputStream(input)) {
            require(readUTF() == "FK journal 1")
            var photos = 0
            fun count() = readUnsignedByte().also { require(it <= 100) }
            val places = List(count()) {
                val name = readUTF()
                val point = readUTF()
                val time = readLong()
                val accuracy = if (readBoolean()) readFloat() else null
                val notes = List(count()) { readLong() }
                val photo = if (!readBoolean()) null else {
                    val w = readInt()
                    val h = readInt()
                    require(++photos <= MAX_MAP_PHOTOS && w in 1..512 && h in 1..512)
                    MapPhoto(w, h, ByteArray(w * h * 3).also { readFully(it) })
                }
                MapPlace(name, point, time, accuracy, notes, photo)
            }
            val route = List(count()) { readUnsignedByte() }
            require(read() == -1)
            MapJournal(places, route)
        }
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
