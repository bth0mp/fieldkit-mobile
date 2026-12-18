package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

// Main-thread only. Keep the exact preview, not a mutable list position or latest.png.
internal class GalleryExport<T : Any> {
    private var pending: Pair<String, T>? = null

    fun begin(image: T): String {
        val token = UUID.randomUUID().toString()
        pending = token to image
        return token
    }

    fun take(token: String?): T? {
        val request = pending ?: return null
        if (request.first != token) return null
        pending = null
        return request.second
    }
}

internal class Gallery(private val root: File) {
    companion object {
        const val LIMIT = 24
        const val MAX_BYTES = 1024 * 1024
        private val name = Regex("[0-9]{1,19}-[0-9a-f]{32}\\.png")
        // Also covers overlapping ViewModels during activity teardown.
        private val lock = Any()
    }

    data class Entry(val id: String) {
        val time get() = id.substringBefore('-').toLong()
    }
    class Full : IOException()

    private val directory = File(root, "gallery")
    private val latest = File(root, "latest.png")

    fun entries(): List<Entry> = synchronized(lock) {
        if (!directory.exists()) return emptyList()
        Files.newDirectoryStream(directory.toPath()).use { paths ->
            paths.asSequence().mapNotNull { path ->
                val id = path.fileName.toString()
                if (name.matches(id) && id.substringBefore('-').toLongOrNull() != null &&
                    Files.isRegularFile(path, NOFOLLOW_LINKS)) Entry(id) else null
            }.take(LIMIT).sortedWith(compareByDescending<Entry> { it.time }.thenBy { it.id }).toList()
        }
    }

    fun keep(encode: (OutputStream) -> Unit): Entry = synchronized(lock) {
        if (entries().size >= LIMIT) throw Full()
        Files.createDirectories(directory.toPath())
        val entry = Entry("${System.currentTimeMillis()}-${UUID.randomUUID().toString().replace("-", "")}.png")
        val target = File(directory, entry.id)
        check(!target.exists())
        publish(target, encode)
        entry
    }

    fun keepEdit(source: GallerySource, encode: (OutputStream) -> Unit): Entry = synchronized(lock) {
        if (!source.matches(read(source.entry))) throw IOException()
        keep(encode)
    }

    private fun file(entry: Entry): File {
        require(name.matches(entry.id))
        val target = File(directory, entry.id)
        if (!Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) throw IOException()
        return target
    }

    fun remove(entry: Entry) = synchronized(lock) { Files.delete(file(entry).toPath()) }
    fun read(entry: Entry) = synchronized(lock) { boundedRead(file(entry)) }

    fun readLatest(): ByteArray? = synchronized(lock) {
        // Recover the previous AtomicFile format before switching to atomic moves.
        val backup = File(root, "latest.png.bak")
        if (backup.exists()) Files.move(backup.toPath(), latest.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        if (latest.exists()) boundedRead(latest) else null
    }

    fun saveLatest(encode: (OutputStream) -> Unit) = synchronized(lock) {
        if (File(root, "latest.png.bak").exists()) throw IOException()
        publish(latest, encode)
    }

    private fun boundedRead(file: File): ByteArray {
        val size = file.length()
        if (size !in 1L..MAX_BYTES.toLong()) throw IOException()
        return DataInputStream(file.inputStream()).use { input -> ByteArray(size.toInt()).also { input.readFully(it) } }
    }

    private fun publish(target: File, encode: (OutputStream) -> Unit) {
        // One reusable staging file bounds debris even if the process dies mid-write.
        val staging = File(target.parentFile, ".image-part")
        try {
            staging.outputStream().use { stream ->
                encode(stream)
                if (stream.channel.size() !in 1L..MAX_BYTES.toLong()) throw IOException()
                stream.fd.sync()
            }
            Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            staging.delete()
        }
    }
}
