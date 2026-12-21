package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.util.concurrent.CancellationException

private const val MAX_FILES = 20
private const val FILE_BYTES = 1_000_000
private const val PACK_BYTES = 5_000_000
private const val RESERVE = 100_000_000L
private const val FORM_FEED: Byte = 12
private const val LINE_FEED: Byte = 10

internal fun importedText(file: File) = ShelfSource(file.name, text = {
    require(file.length() <= FILE_BYTES)
    file.readBytes().decodeToString(throwOnInvalidSequence = true)
})

internal class GuideRow(val name: String, val status: String, val content: ByteArray? = null, val saved: Int = 0) {
    val size = content?.size ?: saved
}

internal class GuidePack(val rows: List<GuideRow>, val omitted: Int, val finished: Boolean = false) {
    val count = rows.count { it.size > 0 }
    val bytes = rows.sumOf { it.size }

    fun confirm(root: File): GuidePack {
        val results = rows.map { row ->
            val data = row.content ?: return@map row
            val name = row.name
            try {
                check(root.mkdirs() || root.isDirectory)
                if (root.usableSpace < RESERVE + data.size) GuideRow(name, "Not enough free space")
                else {
                    publishGuide(root, name) { tmp -> tmp.writeBytes(data) }
                    GuideRow(name, "Imported", saved = data.size)
                }
            } catch (_: FileAlreadyExistsException) {
                GuideRow(name, "Already in Library")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { GuideRow(name, "Couldn’t save copy") }
        }
        return GuidePack(results, omitted, finished = true)
    }
}

private fun safeGuideName(name: String) = name.length in 1..180 && name == name.trim() &&
    !name.startsWith('.') && name.substringBeforeLast('.').isNotBlank() && name.toByteArray().size <= 255 &&
    name.none { it in "/\\:" || it.isISOControl() || it.category == CharCategory.FORMAT || it in "\u2028\u2029" }

// All writers of this app-private shelf share the same final name check. Never hold the
// lock while reading a provider. Android can reject hard links even in private storage.
private val publication = Any()

internal fun publishGuide(root: File, name: String, prepare: (File) -> Unit) {
    require(safeGuideName(name) && name.substringAfterLast('.', "").lowercase() in setOf("txt", "md", "zim"))
    check(root.mkdirs() || root.isDirectory)
    val target = File(root, name)
    require(target.canonicalFile.parentFile == root.canonicalFile)
    fun checkAvailable() {
        if (checkNotNull(root.list()).any { it.equals(name, true) }) throw FileAlreadyExistsException(name)
    }
    checkAvailable()
    val tmp = CopyFiles.create(root)
    try {
        prepare(tmp)
        tmp.outputStreamForSync()
        synchronized(publication) {
            checkAvailable()
            // Same directory, no REPLACE_EXISTING. Incomplete .part files aren't reader inputs.
            Files.move(tmp.toPath(), target.toPath())
        }
    } finally { CopyFiles.release(tmp) }
}

private fun File.outputStreamForSync() = java.io.FileOutputStream(this, true).use { it.fd.sync() }

// Names left by an import that was stopped. Finished .zim, .txt and .md files never match.
internal fun leftoverImports(names: List<String>) = names.filter { it.startsWith("guide-") && it.endsWith(".part") }

// Start-up only. A folder that cannot be read or cleaned is left as it is. A copy that is still running
// in this process keeps its file.
internal fun removeLeftoverImports(root: File) = CopyFiles.removeLeftovers(root)

// Temporary files owned by copies that run in this process. A copy records its file before the first byte,
// and the same lock covers the directory listing, so the cleanup never sees a file that is not recorded yet.
internal object CopyFiles {
    private val owned = HashSet<String>()

    fun create(root: File): File = synchronized(owned) {
        File.createTempFile("guide-", ".part", root).also { owned += it.absolutePath }
    }

    fun release(file: File) = synchronized(owned) {
        owned -= file.absolutePath
        file.delete()
    }

    fun removeLeftovers(root: File) = synchronized(owned) {
        leftoverImports(root.list().orEmpty().toList()).map { File(root, it) }
            .filter { it.isFile && it.absolutePath !in owned }.forEach { it.delete() }
    }
}

internal fun sizeText(bytes: Long) = when {
    bytes >= 1_000_000_000L -> "%.1f GB".format(java.util.Locale.ROOT, bytes / 1e9)
    bytes >= 1_000_000L -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1e6)
    else -> "${bytes / 1000} KB"
}

internal fun importProgressText(copied: Long, total: Long?) =
    "Copying · ${sizeText(copied)}" + (total?.takeIf { it > 0 }?.let { " of ${sizeText(it)}" } ?: "")

// Shown when an import is asked for while other work runs: a second import, or another task such as an index build.
internal fun busyImportText(importing: Boolean): String =
    if (importing) "An import is already running." else "Another task is running. Try again when it ends."

// checkActive runs before each read, so a cancel stops the copy within one buffer.
internal fun copyImport(input: InputStream, output: OutputStream, limit: Long, checkActive: () -> Unit,
                        progress: (Long) -> Unit) {
    val buffer = ByteArray(131072)
    var count = 0L
    var reported = 0L
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) break
        count += n
        require(count <= limit)
        output.write(buffer, 0, n)
        if (count - reported >= 1_048_576L) { reported = count; progress(count) }
    }
    progress(count)
}

// Keep only validated snapshots, not URI grants. Preview never writes to the library.
internal fun <T> previewGuides(root: File, selected: List<T>, displayName: (T) -> String, open: (T) -> InputStream): GuidePack {
    val existing = root.list().orEmpty()
    val ready = mutableListOf<String>()
    val buffer = ByteArray(FILE_BYTES + 1)
    var remaining = PACK_BYTES
    val rows = selected.take(MAX_FILES).mapIndexed { index, source ->
        val fallback = "File ${index + 1}"
        var label = fallback
        try {
            val name = displayName(source)
            if (!safeGuideName(name)) return@mapIndexed GuideRow(fallback, "Unsafe filename")
            label = name
            when {
                name.substringAfterLast('.', "").lowercase() !in setOf("txt", "md") -> GuideRow(name, "Choose .txt or .md")
                existing.any { it.equals(name, true) } -> GuideRow(name, "Already in Library")
                ready.any { it.equals(name, true) } -> GuideRow(name, "Duplicate name in selection")
                remaining == 0 -> GuideRow(name, "Pack limit reached")
                else -> {
                    val limit = minOf(FILE_BYTES, remaining)
                    var size = 0
                    open(source).use { input ->
                        while (size <= limit) {
                            val n = input.read(buffer, size, limit + 1 - size)
                            if (n < 0) break
                            check(n > 0)
                            size += n
                        }
                    }
                    if (size > limit) return@mapIndexed GuideRow(name, if (limit == FILE_BYTES) "Over 1 MB" else "Exceeds 5 MB total")
                    // A form feed is a page break in plain text. Byte 12 never occurs inside a UTF-8 sequence.
                    for (i in 0 until size) if (buffer[i] == FORM_FEED) buffer[i] = LINE_FEED
                    val text = buffer.decodeToString(0, size, throwOnInvalidSequence = true)
                    if (text.removePrefix("\uFEFF").isBlank() || text.any { it.isISOControl() && it !in "\r\n\t" }) {
                        return@mapIndexed GuideRow(name, "Empty or not plain text")
                    }
                    remaining -= size
                    ready.add(name)
                    GuideRow(name, "Ready", buffer.copyOf(size))
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: java.nio.charset.CharacterCodingException) { GuideRow(label, "Not UTF-8 text") }
        catch (_: Exception) { GuideRow(label, "Couldn’t read file") }
    }
    return GuidePack(rows, selected.size - rows.size)
}
