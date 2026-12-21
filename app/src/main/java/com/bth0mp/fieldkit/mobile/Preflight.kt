package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CancellationException

internal fun readableSample(source: ShelfSource, checkActive: () -> Unit): Boolean {
    return try {
        checkActive()
        source.text?.let { return it().isNotBlank() }
        val archive = source.archive?.invoke() ?: return false
        val first = archive.scanTitles("", 1, checkActive).firstOrNull() ?: return false
        checkActive()
        archive.read(first).isNotBlank()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // One revoked link or damaged import must not hide the rest of the shelf.
        false
    }
}

internal enum class ModelCheck { Verified, WrongLength, Mismatch, Unavailable }

// Reuse the download verifier without writing a second copy of the weights.
private object Discard : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

// A file that passed its check stays trusted while its size and time stamp are unchanged, so a reply or a
// dictation does not read the whole model first. Kept for the life of the process, never written to storage.
private data class Checked(val size: Long, val modified: Long, val sha: String)
private val checked = HashMap<String, Checked>()
private fun stamp(file: File, model: LocalModel) = Checked(file.length(), file.lastModified(), model.sha.lowercase())

internal fun checkModelOnce(root: File, model: LocalModel, progress: (Long) -> Unit): ModelCheck {
    val file = model.location(root)
    val now = stamp(file, model)
    val known = synchronized(checked) { checked[file.absolutePath] }
    return if (now.modified > 0 && now.size == model.size && known == now) ModelCheck.Verified else checkModel(root, model, progress)
}

// Reads the whole file. A pass is remembered for checkModelOnce, unless the file changed while it was read.
internal fun checkModel(root: File, model: LocalModel, progress: (Long) -> Unit): ModelCheck {
    val file = model.location(root)
    val before = stamp(file, model)
    val result = readModel(file, model, progress)
    synchronized(checked) {
        if (result == ModelCheck.Verified && before.modified > 0 && before == stamp(file, model)) checked[file.absolutePath] = before
        else checked.remove(file.absolutePath)
    }
    return result
}

// A timed run (the speed test, single or in a series) reads the file every time, so a first and a later
// run compare. Anything else reads it once.
internal fun verifyForRun(root: File, model: LocalModel, timed: Boolean, progress: (Long) -> Unit) =
    if (timed) checkModel(root, model, progress) else checkModelOnce(root, model, progress)

// How often a model file was read in full since the app started. For tests.
internal val modelReads = java.util.concurrent.atomic.AtomicInteger()

private fun readModel(file: File, model: LocalModel, progress: (Long) -> Unit): ModelCheck {
    return try {
        if (!file.isFile) return ModelCheck.Unavailable
        if (file.length() != model.size || model.size <= 0) return ModelCheck.WrongLength
        modelReads.incrementAndGet()
        file.inputStream().use { verifiedCopy(it, Discard, model.size, model.sha.lowercase(), progress) }
        if (file.length() == model.size) ModelCheck.Verified else ModelCheck.Unavailable
    } catch (_: IllegalArgumentException) {
        ModelCheck.Mismatch
    } catch (_: IOException) {
        ModelCheck.Unavailable
    } catch (_: SecurityException) {
        ModelCheck.Unavailable
    }
}
