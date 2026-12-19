package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val FACT_LIMIT = 32
// An expired fact stays on file this long, so a clock that was wrong for a while cannot delete it.
internal const val EXPIRED_KEEP_MS = 30L * 86_400_000L
internal data class ProjectFact(val text: String, val source: String = "", val expires: Long = 0,
                                val changed: Boolean = false) {
    init {
        require(text.isNotBlank() && text.length <= 500 && source.length <= 160 && expires >= 0)
        text.encodeToByteArray(throwOnInvalidSequence = true)
        source.encodeToByteArray(throwOnInvalidSequence = true)
    }

    fun active(now: Long) = expires == 0L || expires > now

    // Only a fact with an expiry, expired EXPIRED_KEEP_MS or more before now, is removed on load.
    fun removableAt(now: Long) = expires != 0L && now - expires >= EXPIRED_KEEP_MS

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

// The exact name is also checked inside the file. No second index of fact text.
internal class ProjectMemory(root: File, private val project: String) {
    init {
        require(project.length in 1..40 && project == project.trim())
        project.encodeToByteArray(throwOnInvalidSequence = true)
    }
    private val dir = File(root, "project-memory-v1")
    private val file = File(dir, fingerprint(project))

    // Returns the facts still on file. Callers offer and send only the active ones.
    // A fact expired 30 days or more ago is removed from the file here. If that rewrite fails, the file
    // is unchanged and every fact on file is returned.
    fun load(now: Long, checkActive: () -> Unit = {}): List<ProjectFact> = synchronized(lock) {
        val all = readAll()
        val kept = all.filterNot { it.removableAt(now) }
        if (kept.size != all.size && runCatching { replace(all, kept, checkActive) }.isFailure) all else kept
    }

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
