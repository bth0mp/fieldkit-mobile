package com.bth0mp.fieldkit.mobile

import java.io.File

internal fun LocalModel.canMeasure(installed: Boolean, fit: Fit) = installed && fit.allowed && isGgufChat()

internal const val CHECK_QUESTION = "What is the capital of France?"
internal data class PhoneResult(val firstMs: Long, val totalMs: Long, val answer: String) {
    val label get() = "First text: $firstMs ms · Total: $totalMs ms"
}

internal class ResponseClock(private val start: Long) {
    private var first: Long? = null

    fun observe(text: String, now: Long) {
        if (first == null && text.isNotBlank()) first = now
    }

    fun finish(answer: String, end: Long): PhoneResult {
        val visible = checkNotNull(first)
        check(answer.isNotBlank() && visible in start..end)
        return PhoneResult(visible - start, end - start, answer)
    }
}

// Includes file verification, model loading and cleanup. No project, chat or library data.
internal suspend fun LocalModel.phoneCheck(root: File): PhoneResult {
    fun now() = System.nanoTime() / 1_000_000L
    val clock = ResponseClock(now())
    val reply = replyGguf(root, ReplyOptions(), emptyList(), CHECK_QUESTION, limit = 48) {
        clock.observe(it, now())
    }
    return clock.finish(reply, now())
}
