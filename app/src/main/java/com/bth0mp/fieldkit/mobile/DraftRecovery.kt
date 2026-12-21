package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

internal data class DraftCopy(val version: UUID, val texts: Map<HomeMode, String>)

private fun HomeMode.accepts(text: String) = text.length <= limit && canSave(text)

// One lock for the Home drafts file and for what is kept under its switch, the Chats message (UnsentMessage.kt).
// Turn off and erase then never overlaps a write of either. A write that is half done finishes first and is
// erased with the rest, and a write that comes later finds the switch gone.
internal val recoveryFiles = Any()

// File presence is the opt-in. Never let a late writer recreate a disabled copy.
internal class DraftFile(private val file: File, private val sync: (FileOutputStream) -> Unit = { it.fd.sync() }) {
    private val temp = File(file.parentFile, "${file.name}.tmp")

    fun read(): DraftCopy? = synchronized(recoveryFiles) {
        Files.deleteIfExists(temp.toPath())
        if (Files.notExists(file.toPath())) return null
        DataInputStream(file.inputStream().buffered()).use { input ->
            val version = UUID(input.readLong(), input.readLong())
            val count = input.readInt()
            require(count in 0..HomeMode.entries.size)
            val texts = buildMap {
                repeat(count) {
                    val mode = HomeMode.valueOf(input.readUTF())
                    val text = input.readUTF()
                    require(mode.accepts(text) && put(mode, text) == null)
                }
            }
            require(input.read() == -1)
            DraftCopy(version, texts)
        }
    }

    fun save(expected: DraftCopy?, texts: Map<HomeMode, String>): DraftCopy = synchronized(recoveryFiles) {
        check(read() == expected)
        require(texts.all { (mode, text) -> mode.accepts(text) })
        val next = DraftCopy(UUID.randomUUID(), texts.toMap())
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeLong(next.version.mostSignificantBits)
                out.writeLong(next.version.leastSignificantBits)
                out.writeInt(texts.size)
                texts.forEach { (mode, text) -> out.writeUTF(mode.name); out.writeUTF(text) }
                out.flush()
                sync(stream)
            }
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            next
        } finally { temp.delete() }
    }

    fun erase(expected: DraftCopy?) = synchronized(recoveryFiles) {
        // A null expectation is only for explicit removal of an unreadable file.
        if (expected == null) check(runCatching { read() }.getOrNull() == null)
        else check(read() == expected)
        Files.deleteIfExists(temp.toPath())
        // The unsent Chats message is kept under the same switch and goes with it. It goes first and the Home
        // file last: when a delete fails, the Home copy is still there, so a retry passes the check above.
        Files.deleteIfExists(unsentFile(file).toPath())
        Files.deleteIfExists(file.toPath())
    }
}

// Main-thread state, owned by the same ViewModel as Home. Only one I/O operation at a time.
internal class DraftRecovery(private val home: HomeComposer, private val file: DraftFile, private val scope: CoroutineScope) {
    private var copy by mutableStateOf<DraftCopy?>(null)
    private var timer by mutableStateOf<Job?>(null)
    var pending by mutableStateOf<Map<HomeMode, String>>(emptyMap())
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    val enabled get() = copy != null
    val saving get() = busy || timer != null
    val invalid get() = HomeMode.entries.filter {
        val text = home.text(it)
        text.isNotEmpty() && !it.accepts(text)
    }

    init { home.changed = { schedule() } }

    // Recovered slots take priority until reviewed. Keep the last good copy for invalid input.
    private fun snapshot() = buildMap {
        for (mode in HomeMode.entries) {
            val text = home.text(mode)
            val value = pending[mode] ?: when {
                text.isEmpty() -> null
                mode.accepts(text) -> text
                else -> copy?.texts?.get(mode)
            }
            if (value != null) put(mode, value)
        }
    }

    private fun schedule() {
        if (!enabled || busy || failed) return
        timer?.cancel()
        timer = scope.launch {
            delay(450)
            timer = null
            flush()
        }
    }

    private fun update(action: suspend () -> Unit): Job {
        check(!busy)
        timer?.cancel()
        timer = null
        busy = true
        return scope.launch {
            try {
                action()
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                busy = false
            }
            // Input may have changed during a disk operation, including initial load.
            if (enabled && !failed && snapshot() != copy?.texts) schedule()
        }
    }

    fun load() = update {
        copy = withContext(Dispatchers.IO) { file.read() }
        pending = copy?.texts.orEmpty()
    }

    fun enable(): Job {
        check(!enabled && !failed)
        return flush()
    }

    private fun flush() = update {
        val before = copy
        val texts = snapshot()
        if (before?.texts != texts) copy = withContext(Dispatchers.IO) { file.save(before, texts) }
    }

    fun restore(mode: HomeMode, reviewed: String): Boolean {
        if (busy || failed || pending[mode] != reviewed || home.occupied(mode)) return false
        pending = pending - mode
        home.mode = mode
        home.input = reviewed
        return true
    }

    fun discard(mode: HomeMode, reviewed: String) = update {
        val before = checkNotNull(copy)
        check(pending[mode] == reviewed)
        val current = home.text(mode)
        val remaining = if (mode.accepts(current)) before.texts + (mode to current) else before.texts - mode
        copy = withContext(Dispatchers.IO) { file.save(before, remaining) }
        pending = pending - mode
    }

    fun disable() = update {
        val before = copy
        check(before != null || failed)
        withContext(Dispatchers.IO) { file.erase(before) }
        copy = null
        pending = emptyMap()
    }
}
