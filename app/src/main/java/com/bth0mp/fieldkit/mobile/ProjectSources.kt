package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val PROJECT_FILE_LIMIT = 12
internal val ShelfSource.projectKey get() = fingerprint(identity)

// Pin private copies by body and archives by edition, never by display name alone.
internal fun ShelfSource.version() = archive?.invoke()?.stamp() ?: fingerprint(requireNotNull(text).invoke())

internal data class FileSelection(val versions: Map<String, String>) {
    fun allows(passage: Passage) = passage.sourceCount in 1..3 && passage.links.size == passage.sourceCount &&
        passage.links.all { versions[it.key] == it.edition.ifEmpty { it.digest } }

    fun search(question: String, files: List<ShelfSource>, checkActive: () -> Unit = {}): Evidence {
        if (versions.isEmpty()) return Evidence(emptyList(), 0, false)
        val byKey = files.groupBy { it.projectKey }
        val allowed = versions.map { (key, expected) ->
            val file = byKey[key]?.singleOrNull() ?: return Evidence(emptyList(), 1, false)
            // Verify the object actually used by retrieval, one file at a time.
            if (file.archive == null) ShelfSource(file.name, text = {
                requireNotNull(file.text).invoke().also { check(fingerprint(it) == expected) }
            }, identity = file.identity)
            else ShelfSource(file.name, archive = {
                file.archive.invoke().also { check(it.stamp() == expected) }
            }, findBodies = file.findBodies, identity = file.identity)
        }
        val result = retrieve(question, allowed, checkActive)
        if (result.unavailable > 0) return result.copy(matches = emptyList(), suggestions = emptyList())
        if (!(result.matches + result.suggestions).all(::allows)) return Evidence(emptyList(), 1, false)
        return result
    }
}

internal class ProjectSources(root: File, project: String) {
    init {
        require(project.length in 1..40 && project == project.trim())
        project.encodeToByteArray(throwOnInvalidSequence = true)
    }
    private val dir = File(root, "project-files-v1")
    private val target = File(dir, fingerprint(project))

    fun load(): FileSelection {
        if (!target.exists()) return FileSelection(emptyMap())
        require(target.length() in 0..(PROJECT_FILE_LIMIT * 130L))
        val rows = target.readLines()
        require(rows.size <= PROJECT_FILE_LIMIT)
        val pair = Regex("[0-9a-f]{1,64}:[0-9a-f]{1,64}")
        val versions = rows.associate {
            require(pair.matches(it))
            it.substringBefore(':') to it.substringAfter(':')
        }
        require(versions.size == rows.size)
        return FileSelection(versions)
    }

    fun save(files: List<ShelfSource>, checkActive: () -> Unit = {}): FileSelection {
        require(files.size <= PROJECT_FILE_LIMIT && files.distinctBy { it.projectKey }.size == files.size)
        val versions = files.associate {
            checkActive()
            it.projectKey to it.version()
        }
        check(dir.isDirectory || dir.mkdirs())
        val temp = File.createTempFile("selection", ".tmp", dir)
        try {
            temp.outputStream().use { stream ->
                stream.write(versions.entries.joinToString("\n") { "${it.key}:${it.value}" }.toByteArray())
                stream.fd.sync()
            }
            checkActive()
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
        return FileSelection(versions)
    }
}
