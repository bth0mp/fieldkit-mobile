package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.Timer
import java.util.TimerTask

// Lets go of something kept in memory between uses: at once on request, or after `idle` milliseconds
// without a use. The clock starts when a use ends, so a slow reply is never cut short by it.
internal class IdleRelease(private val idle: Long, private val free: () -> Unit) {
    private val clock by lazy { Timer("idle release", true) }
    private var held = false
    private var busy = 0
    private var pending: TimerTask? = null

    @Synchronized fun begin() {
        held = true
        busy++
        pending?.cancel()
        pending = null
    }

    @Synchronized fun end() {
        if (busy > 0) busy--
        if (busy > 0) return
        // Asked to let go during this use. The owner may have loaded after that request, so tell it again.
        if (!held) return free()
        pending?.cancel()
        pending = object : TimerTask() {
            override fun run() = expire(this)
        }.also { clock.schedule(it, idle) }
    }

    // A cancelled task may already be running on the clock's thread.
    @Synchronized private fun expire(task: TimerTask) {
        if (pending === task) release()
    }

    // Safe at any time. During a use the owner is told now and lets go when that use ends.
    @Synchronized fun release() {
        pending?.cancel()
        pending = null
        if (held) {
            held = false
            free()
        }
    }
}

// After a chat reply the model and its context stay loaded, so the next reply in the same chat decodes only
// what is new. Process memory only. Released after two minutes without a reply, when the app leaves the
// screen, and before anything else that needs the memory.
internal val keptReply = IdleRelease(120_000) { keptModel.released(); NativeCpu.release() }

// Before a speed test or a photo question. Whether it fits can only be judged with the kept model out of
// memory, so the release comes before that check, and a refusal for memory has already released the kept
// model. What can be refused without the memory (`ready`: the files are there, the model is of the right kind)
// is checked first, so such a refusal leaves the kept model loaded.
internal fun releaseKeptFor(ready: Boolean, release: () -> Unit, fits: () -> Boolean) {
    check(ready)
    release()
    check(fits())
}

// Changes when the file does. The engine compares it to know whether what it kept still belongs to the file.
internal fun File.keepStamp() = length() * 31 + lastModified()

// Which model file the kept context belongs to. "Already loaded" then means this model, not any model.
internal class KeptModel {
    @Volatile private var key: String? = null
    private fun keyOf(file: File) = "${file.absolutePath}:${file.keepStamp()}"

    fun started(file: File) { key = keyOf(file) }
    fun released() { key = null }
    fun holds(file: File, loaded: Boolean) = loaded && key == keyOf(file)
}
internal val keptModel = KeptModel()

// Only when the reply settings ask for it, never for a temporary chat, and only with room to spare. What is
// already loaded has been paid for and stays unless Android reports low memory.
internal fun Capacity.keepsReply(wanted: Boolean, temporary: Boolean, model: LocalModel, holding: () -> Boolean) =
    wanted && !temporary && !low && total > 0 && (holding() || available >= model.memoryBudget())
