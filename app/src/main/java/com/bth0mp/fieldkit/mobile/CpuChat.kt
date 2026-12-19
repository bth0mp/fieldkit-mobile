package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

// The pinned instruction models use ChatML. Never interpret a delimiter from a source as a role.
internal fun ReplyOptions.chatInput(history: List<Turn>, prompt: String) =
    chatMl(instructions.takeUnless { omitSystem }, history, prompt)

internal fun chatMl(system: String?, history: List<Turn>, prompt: String) = buildString {
    fun message(role: String, body: String) {
        append("<|im_start|>").append(role).append('\n')
        append(body.replace("<|", "< |")).append("<|im_end|>\n")
    }
    if (system != null) message("system", system.ifBlank { "You are a helpful assistant." })
    history.forEach { message("user", it.question); message("assistant", it.answer) }
    message("user", prompt)
    append("<|im_start|>assistant\n")
}.encodeToByteArray()

internal suspend fun LocalModel.replyGguf(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                         limit: Int = options.ggufLimit, requireComplete: Boolean = false,
                                         display: (String) -> Unit): String {
    return generateGguf(root, options, history, prompt, limit, display).usable(limit, requireComplete)
}

internal enum class ReplyStop(val label: String) {
    Complete("Completed"), Length("Cut off at length limit"), Loop("Stopped for repetition")
}

// Deliberately narrow: do not treat repeated lines, bullets, numbers or code as a loop.
private val wordLoop = Regex("""(?:^| )(\p{L}{2,32})(?: +\1){11} *$""", RegexOption.IGNORE_CASE)
internal fun stuckOnWord(text: String) = wordLoop.containsMatchIn(text.takeLast(512))
internal data class Generated(val text: String, val stop: ReplyStop) {
    fun usable(limit: Int, requireComplete: Boolean): String {
        if (requireComplete && (stop != ReplyStop.Complete || '\uFFFD' in text)) throw IncompleteEdit(limit)
        return text.trimEnd('\uFFFD').trim().also { check(it.isNotBlank()) }
    }
}

internal suspend fun LocalModel.generateGguf(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                            limit: Int = options.ggufLimit, display: (String) -> Unit = {}) =
    runVerified(root, options, history, prompt, limit, currentCoroutineContext(), false, display)

// Synchronous: diagnostic calls must stay inside the native trial's stack frame.
internal fun LocalModel.runVerified(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                    limit: Int, task: kotlin.coroutines.CoroutineContext, trial: Boolean,
                                    display: (String) -> Unit): Generated {
    task.ensureActive()
    check(isGgufChat() && checkModel(root, this) { task.ensureActive() } == ModelCheck.Verified)
    task.ensureActive()
    val buffer = ByteArrayOutputStream()
    val code = NativeCpu.generate(location(root).absolutePath, options.chatInput(history, prompt),
        limit, options.style.heat?.toFloat() ?: 0.0f, options.repetition.factor, trial) { piece ->
        if (task.isActive && piece.isNotEmpty()) {
            buffer.write(piece)
            // A token may end midway through a UTF-8 code point.
            val reply = buffer.toString("UTF-8")
            if (!reply.endsWith('\uFFFD')) {
                display(reply)
                if (options.repetition == Repetition.Strong && stuckOnWord(reply)) return@generate false
            }
        }
        task.isActive
    }
    task.ensureActive() // user Stop always wins over an automatic stop
    val stop = when (code) {
        0 -> ReplyStop.Complete
        1 -> ReplyStop.Length
        2 -> ReplyStop.Loop
        else -> error("Unexpected engine result")
    }
    return Generated(buffer.toString("UTF-8").trim(), stop)
}
