package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

internal const val STORAGE_RESERVE = 150_000_000L
internal fun LocalModel.partial(root: File) = File(root, "$key.part")
internal fun LocalModel.discardPartial(root: File) = partial(root).let { !it.exists() || it.delete() }
    .also { if (it) clearPin(root) }

// A finished file that fails its size or SHA-256 check. `removed` says whether the bad file could be deleted.
internal class ChecksumFailure(name: String, removed: Boolean = true) : IllegalArgumentException(
    "Verification failed for $name. The file did not match its SHA-256 checksum and " +
        if (removed) "was removed. It must be downloaded again."
        else "could not be removed. Discard it under Models, then download it again.")

// A metered connection asks once per batch before a download starts or resumes. An unreadable state never blocks.
internal fun needsMeteredAnswer(metered: Boolean?, approved: Boolean) = metered == true && !approved

internal data class MeteredAsk(val files: List<LocalModel>, val activate: Boolean, val bytes: Long)

// A pause request only pauses a download that is running. An import is cancelled, not paused, and a
// transfer that has ended has nothing left to pause.
internal fun pausesTransfer(active: Boolean, importing: Boolean) = active && !importing

internal fun transferStatus(percent: Int, pausing: Boolean) = when {
    pausing -> "Pausing…"
    percent == 100 -> "Verifying"
    else -> "$percent%"
}

internal data class DownloadResponse(val code: Int, val range: String?, val body: InputStream,
                                     val length: Long = -1, val encoding: String? = null)

private val sink = object : OutputStream() {
    override fun write(b: Int) = Unit
    override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

internal fun LocalModel.transfer(root: File, progress: (Long) -> Unit, open: (String?) -> DownloadResponse) {
    val part = partial(root)
    val saved = part.length()
    require(saved in 0..size)
    progress(saved)
    if (saved < size) {
        check(root.usableSpace > size - saved + STORAGE_RESERVE)
        val response = open(if (saved > 0) "bytes=$saved-" else null)
        response.body.use { input ->
            require(response.encoding == null || response.encoding.equals("identity", true))
            val offset = when (response.code) {
                206 -> {
                    // Only accept the exact open-ended suffix of this pinned file.
                    require(saved > 0 && response.range.equals("bytes $saved-${size - 1}/$size", true))
                    saved
                }
                200 -> { require(response.range == null); 0L }
                else -> error("Unexpected download status ${response.code}")
            }
            require(response.length == -1L || response.length == size - offset)
            // Don't truncate a saved prefix on headers alone: the body may never arrive.
            val buffer = ByteArray(131072)
            var n = input.read(buffer)
            check(n > 0)
            require(n <= size - offset)
            progress(offset)
            FileOutputStream(part, offset > 0).use { output ->
                // A full response releases the old prefix before budgeting the restart.
                check(root.usableSpace > size - offset + STORAGE_RESERVE)
                var count = offset
                var nextSpaceCheck = offset + 8_000_000L
                while (n >= 0) {
                    require(n <= size - count)
                    output.write(buffer, 0, n)
                    count += n
                    progress(count)
                    if (count >= nextSpaceCheck) {
                        check(root.usableSpace > size - count + STORAGE_RESERVE)
                        nextSpaceCheck = count + 8_000_000L
                    }
                    n = input.read(buffer)
                }
                check(count == size)
                output.fd.sync()
            }
        }
    }
    // Also handles cancellation/process death between the last write and publication.
    try {
        part.inputStream().use { input -> verifiedCopy(input, sink, size, sha) { progress(size) } }
    } catch (badFile: IllegalArgumentException) {
        throw ChecksumFailure(name, discardPartial(root))
    }
    progress(size)
    val target = location(root)
    check(part.length() == size && (!target.exists() || target.length() != size) && part.renameTo(target))
    clearPin(root)
}
