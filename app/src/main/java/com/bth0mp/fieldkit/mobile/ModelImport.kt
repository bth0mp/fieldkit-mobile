package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean

// One private staging slot, never a resumable download or a model location.
private val importingFile = AtomicBoolean()
private fun staging(root: File) = File(root, "chat-gguf.importing")

internal fun clearInterruptedImport(root: File) {
    if (!importingFile.compareAndSet(false, true)) return
    try { staging(root).delete() } finally { importingFile.set(false) }
}

internal fun LocalModel.importGguf(root: File, open: () -> InputStream,
                                  free: () -> Long, progress: (Long) -> Unit) {
    require(isGgufChat())
    check(importingFile.compareAndSet(false, true))
    val temp = staging(root)
    try {
        val target = location(root)
        check(!target.exists() && partial(root).length() == 0L)
        Files.deleteIfExists(temp.toPath())
        check(free() > size + STORAGE_RESERVE)
        progress(0)
        open().buffered().use { input ->
            input.mark(4)
            require("GGUF".all { input.read() == it.code })
            input.reset()
            FileOutputStream(temp).use { output ->
                var nextCheck = 0L
                var previous = 0L
                verifiedCopy(input, output, size, sha) { count ->
                    check(count > previous)
                    previous = count
                    progress(count)
                    if (count >= nextCheck) {
                        check(free() > size - count + STORAGE_RESERVE)
                        nextCheck = count + 8_000_000L
                    }
                }
                output.fd.sync()
            }
        }
        // Recheck cancellation after provider close and sync, before committing.
        progress(size)
        check(partial(root).length() == 0L)
        Files.move(temp.toPath(), target.toPath())
    } finally {
        try { temp.delete() } finally { importingFile.set(false) }
    }
}
