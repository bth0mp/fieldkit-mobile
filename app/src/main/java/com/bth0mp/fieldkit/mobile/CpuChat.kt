package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

// The pinned instruction models use ChatML. Never interpret a delimiter from a source as a role.
internal fun chatMl(system: String, history: List<Turn>, prompt: String) = buildString {
    fun message(role: String, body: String) {
        append("<|im_start|>").append(role).append('\n')
        append(body.replace("<|", "< |")).append("<|im_end|>\n")
    }
    message("system", system.ifBlank { "You are a helpful assistant." })
    history.forEach { message("user", it.question); message("assistant", it.answer) }
    message("user", prompt)
    append("<|im_start|>assistant\n")
}.encodeToByteArray()

internal suspend fun LocalModel.replyGguf(root: File, options: ReplyOptions, history: List<Turn>, prompt: String,
                                         limit: Int = options.length.tokens ?: 384, requireComplete: Boolean = false,
                                         display: (String) -> Unit): String {
    var pieces = 0
    val task = currentCoroutineContext()
    check(isGgufChat() && checkModel(root, this) { task.ensureActive() } == ModelCheck.Verified)
    val buffer = ByteArrayOutputStream()
    NativeCpu.chat(location(root).absolutePath, chatMl(options.instructions, history, prompt),
        limit, options.style.heat?.toFloat() ?: 0.0f) { piece ->
        if (task.isActive && piece.isNotEmpty()) {
            pieces++
            buffer.write(piece)
            // A token may end midway through a UTF-8 code point.
            val reply = buffer.toString("UTF-8")
            if (!reply.endsWith('\uFFFD')) display(reply)
        }
        task.isActive
    }
    task.ensureActive()
    if (requireComplete) {
        check(pieces < limit)
        return buffer.toByteArray().decodeToString(throwOnInvalidSequence = true).trim().also { check(it.isNotBlank()) }
    }
    return buffer.toString("UTF-8").trimEnd('\uFFFD').trim().also { check(it.isNotBlank()) }
}
