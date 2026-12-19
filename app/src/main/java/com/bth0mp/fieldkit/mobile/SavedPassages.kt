package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal const val COPY_LIMIT = 30

// Never persist provider identifiers or even the display name. One copy per exact body.
internal class SavedPassages(private val file: File, private val sync: (FileOutputStream) -> Unit = { it.fd.sync() }) {
    private companion object { val lock = Any() }

    private fun copy(body: String): Passage {
        require(body.isNotBlank() && body.length <= 950)
        return Passage("Saved passage", body)
    }

    fun read(): List<Passage> = synchronized(lock) {
        if (Files.notExists(file.toPath())) return emptyList()
        DataInputStream(file.inputStream().buffered()).use { input ->
            val count = input.readInt()
            require(count in 0..COPY_LIMIT)
            val items = List(count) { copy(input.readUTF()) }
            require(input.read() == -1 && items.distinct().size == count)
            items
        }
    }

    fun save(source: Passage): List<Passage> = synchronized(lock) {
        val item = copy(source.body)
        val items = read()
        if (item in items) return items
        require(items.size < COPY_LIMIT)
        replace(listOf(item) + items)
    }

    // A list that cannot be read is kept beside the file, and the list starts empty.
    fun readOrSetAside(): Pair<List<Passage>, File?> = synchronized(lock) {
        try { read() to null } catch (e: Exception) {
            if (!e.isDamage()) throw e
            emptyList<Passage>() to file.setAside()
        }
    }

    fun deleteConfirmed(item: Passage): List<Passage> = synchronized(lock) {
        val items = read()
        require(item in items)
        replace(items - item)
    }

    private fun replace(items: List<Passage>): List<Passage> {
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeInt(items.size)
                items.forEach { out.writeUTF(it.body) }
                out.flush()
                sync(stream)
            }
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            return items
        } finally { temp.delete() }
    }
}
