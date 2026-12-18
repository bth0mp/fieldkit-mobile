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

internal fun checkModel(root: File, model: LocalModel, progress: (Long) -> Unit): ModelCheck {
    val file = model.location(root)
    return try {
        if (!file.isFile) return ModelCheck.Unavailable
        if (file.length() != model.size || model.size <= 0) return ModelCheck.WrongLength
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
