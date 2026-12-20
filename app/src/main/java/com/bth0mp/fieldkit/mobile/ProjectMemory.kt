package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val FACT_LIMIT = 32
internal data class ProjectFact(val text: String, val source: String = "", val expires: Long = 0,
                                val changed: Boolean = false) {
    init {
        require(text.isNotBlank() && text.length <= 500 && source.length <= 160 && expires >= 0)
        text.encodeToByteArray(throwOnInvalidSequence = true)
        source.encodeToByteArray(throwOnInvalidSequence = true)
    }

    // Decides what is offered and sent, never what is deleted: the phone's clock can be wrong.
    fun active(now: Long) = expires == 0L || expires > now

    // A comparison hint, never a decision about which version is true.
    private val subject = text.lowercase().substringBefore(':').substringBefore('=')
        .trim().split(Regex("\\s+"), limit = 3).let { words ->
            if (words.first() in setOf("use", "prefer", "avoid") || words.getOrNull(1) in verbs) words.first()
            else words.take(2).joinToString(" ")
        }

    fun conflicts(others: List<ProjectFact>) = others.any { it.text != text && subject == it.subject }

    private companion object {
        val verbs = setOf("is", "are", "was", "has", "will", "should")
    }
}

internal fun List<ProjectFact>.matching(query: String, now: Long) = filter {
    it.active(now) && (it.text.contains(query, true) || it.source.contains(query, true))
}

// What a save writes: every fact on file except the one being edited, then the new wording. Expired facts are
// kept, because a save must not delete what the user did not choose to forget. Null when there is no room or
// the same fact is already on file.
internal fun factsAfterSave(saved: List<ProjectFact>, previous: ProjectFact?, candidate: ProjectFact): List<ProjectFact>? =
    (saved.filter { it != previous } + candidate).takeIf { it.size <= FACT_LIMIT && it.distinct().size == it.size }

// The exact name is also checked inside the file. No second index of fact text.
internal class ProjectMemory(root: File, private val project: String) {
    init {
        require(project.length in 1..40 && project == project.trim())
        project.encodeToByteArray(throwOnInvalidSequence = true)
    }
    private val dir = File(root, "project-memory-v1")
    private val file = File(dir, fingerprint(project))

    // Returns every fact on file and removes nothing. What counts as expired depends on the phone's clock.
    // A clock that was wrong when a fact was saved, or is wrong now, must not delete it, so only Forget
    // removes a fact. Callers offer and send the active ones only.
    fun load(): List<ProjectFact> = synchronized(lock) { readAll() }

    private fun readAll(): List<ProjectFact> {
        if (!file.exists()) return emptyList()
        require(file.length() in 1..70000L)
        return DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readUTF() == project)
            val size = input.readUnsignedByte()
            require(size in 1..FACT_LIMIT)
            val facts = List(size) { ProjectFact(input.readUTF(), input.readUTF(), input.readLong(), input.readBoolean()) }
            require(input.read() == -1 && facts.distinct().size == size)
            facts
        }
    }

    fun replace(expected: List<ProjectFact>, next: List<ProjectFact>, checkActive: () -> Unit = {}) = synchronized(lock) {
        require(next.size <= FACT_LIMIT && next.distinct().size == next.size)
        check(expected == readAll())
        checkActive()
        if (next.isEmpty()) {
            if (expected.isNotEmpty()) Files.delete(file.toPath())
            return@synchronized
        }
        check(dir.isDirectory || dir.mkdirs())
        val temp = File.createTempFile("facts", ".tmp", dir)
        try {
            temp.outputStream().use { stream ->
                val output = DataOutputStream(stream.buffered())
                output.writeUTF(project)
                output.writeByte(next.size)
                for (fact in next) {
                    output.writeUTF(fact.text)
                    output.writeUTF(fact.source)
                    output.writeLong(fact.expires)
                    output.writeBoolean(fact.changed)
                }
                output.flush()
                stream.fd.sync()
            }
            checkActive()
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            Unit
        } finally { temp.delete() }
    }

    companion object {
        private val lock = Any()

        // Also let users forget facts after the last chat was moved or deleted. Unreadable files are listed apart.
        internal class Scan(val projects: List<String>, val damaged: List<File>)

        fun scan(root: File) = synchronized(lock) {
            val dir = File(root, "project-memory-v1")
            if (!dir.exists()) return@synchronized Scan(emptyList(), emptyList())
            val names = mutableListOf<String>()
            val damaged = mutableListOf<File>()
            Files.newDirectoryStream(dir.toPath()).use { paths ->
                for (path in paths) {
                    val file = path.toFile()
                    if (file.extension == "tmp") { file.delete(); continue }
                    // The whole file is read, not just the name at its start: a project is listed only
                    // when it can be opened.
                    val name = try {
                        DataInputStream(file.inputStream()).use { it.readUTF() }
                            .takeIf { it.length in 1..40 && fingerprint(it) == file.name }
                            ?.also { ProjectMemory(root, it).readAll() }
                    } catch (e: Exception) { if (!e.isDamage()) throw e; null }
                    if (name != null) names += name else damaged += file
                }
            }
            Scan(names.sorted(), damaged.sortedBy { it.name })
        }

        // Only a file that cannot be read as project memory can be removed this way.
        fun removeDamaged(root: File, file: File) = synchronized(lock) {
            check(file in scan(root).damaged)
            check(file.delete())
        }
    }
}
