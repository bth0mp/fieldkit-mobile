package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// Small no-backup records. Never publish half a queue or combine two generations.
internal fun File.publishRecord(block: DataOutputStream.() -> Unit) {
    val temp = File.createTempFile("pending", ".tmp", parentFile)
    try {
        temp.outputStream().use { out ->
            DataOutputStream(out.buffered()).apply { block(); flush() }
            out.fd.sync()
        }
        Files.move(temp.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } finally { temp.delete() }
}

internal fun <T> File.record(block: DataInputStream.() -> T): T {
    require(length() in 1..524288L)
    return DataInputStream(inputStream().buffered()).use { input -> input.block().also { check(input.read() == -1) } }
}

private fun LocalModel.pin(root: File) = File(root, "$key.part.id")

internal fun LocalModel.pinTransfer(root: File) {
    val id = fingerprint("$repo\n$revision\n$file\n$size\n$sha")
    val marker = pin(root)
    if (partial(root).length() > 0) {
        check(marker.isFile && marker.record { readUTF() } == id) { "Unrecognized partial" }
    } else marker.publishRecord { writeUTF(id) }
}

internal fun LocalModel.clearPin(root: File) { pin(root).delete() }

private data class Preparation(val models: List<LocalModel>, val indexes: Map<String, String>)

internal class PreparationQueue(root: File) {
    private val file = File(root, "preparation-v1")
    private companion object { val lock = Any() }

    private fun read(): Preparation = synchronized(lock) { readLocked() }

    private fun validate(model: LocalModel) {
        require(model.sha.matches(Regex("[a-f0-9]{64}")) && model.size in 1..4_000_000_000L)
        require(model.name.length <= 512 && model.repo.length <= 324 && model.file.length <= 512)
        require(model in catalog || model in visionFiles || model == voiceModel || model == pictureModel ||
            (safeModelPath(model.repo, model.file) && model.revision.matches(Regex("[a-f0-9]{40}"))))
    }

    private fun readLocked(): Preparation {
        if (!file.exists()) return Preparation(emptyList(), emptyMap())
        return file.record {
            val models = List(readInt().also { require(it in 0..64) }) {
                LocalModel(readUTF(), readUTF(), readUTF(), readUTF(), readLong(), readUTF()).also(::validate)
            }
            val indexes = buildMap { repeat(readInt().also { require(it in 0..64) }) { put(readUTF(), readUTF()) } }
            Preparation(models, indexes)
        }
    }

    private fun edit(change: Preparation.() -> Preparation) = synchronized(lock) {
        val next = readLocked().change()
        require(next.models.size <= 64 && next.indexes.size <= 64)
        file.publishRecord {
            writeInt(next.models.size)
            for (m in next.models) {
                require(m.name.length <= 512 && m.repo.length <= 324 && m.file.length <= 512)
                writeUTF(m.name); writeUTF(m.repo); writeUTF(m.revision); writeUTF(m.file); writeLong(m.size); writeUTF(m.sha)
            }
            writeInt(next.indexes.size)
            next.indexes.forEach { (key, stamp) -> writeUTF(key); writeUTF(stamp) }
        }
    }

    fun models() = read().models
    fun indexes() = read().indexes
    fun enqueue(chosen: List<LocalModel>) = edit {
        chosen.forEach(::validate)
        val all = models + chosen
        val unique = all.distinctBy { it.key }
        check(all.all { candidate -> unique.first { it.key == candidate.key } == candidate })
        copy(models = unique)
    }
    fun finish(model: LocalModel) = edit { copy(models = models - model) }
    fun index(identity: String, stamp: String) = edit {
        require(identity.length <= 1024 && stamp.length <= 64)
        check(identity !in indexes || indexes[identity] == stamp)
        copy(indexes = indexes + (identity to stamp))
    }
    fun forgetIndex(identity: String) = edit { copy(indexes = indexes - identity) }
    // The file left the library, so its unfinished request must not block a later file of the same name.
    // An unreadable queue does not block the removal.
    fun forgetRemoved(identity: String) { runCatching { if (identity in indexes()) forgetIndex(identity) } }
}
