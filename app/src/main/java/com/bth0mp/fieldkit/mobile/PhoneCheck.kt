package com.bth0mp.fieldkit.mobile

import java.io.File
import kotlinx.coroutines.ensureActive

internal fun LocalModel.canMeasure(installed: Boolean, fit: Fit) = installed && fit.allowed && isGgufChat()

internal const val CHECK_QUESTION = "What is the capital of France?"
internal data class PhoneResult(val firstMs: Long, val totalMs: Long, val answer: String,
                               val warm: Boolean = false, val peakBytes: Long = 0,
                               val stop: ReplyStop = ReplyStop.Complete, val power: String = "") {
    // This diagnostic only runs CHECK_QUESTION. Finding one word never proves correctness.
    val label get() = buildString {
        val repeats = repeatedWindows(answer)
        append(if (warm) "Warm" else "Cold")
        append(" · First text: $firstMs ms · Total: $totalMs ms")
        if (!Regex("""\bParis\b""", RegexOption.IGNORE_CASE).containsMatchIn(answer))
            append("\nExpected word missing: Paris. Try another model.")
        if (repeats >= 6) append("\nRepetitive output. Don’t rely on this reply.")
        append("\nCheck the answer yourself. Timing only measures speed.")
        append("\n${stop.label} · $repeats repeated four-word groups")
        append(if (peakBytes > 0) "\nSampled peak RAM: ${peakBytes / 1_048_576} MiB" else "\nRAM unavailable")
        if (power.isNotEmpty()) append("\n$power")
    }
}

internal fun repeatedWindows(text: String): Int {
    val windows = text.trim().lowercase().split(Regex("\\s+")).windowed(4)
    return windows.size - windows.distinct().size
}

internal fun Capacity.canCompare(model: LocalModel) = !low && total > 0 && available >= model.memoryBudget() &&
    model.canMeasure(true, fit(model, installed = true))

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

// One cold run or one scoped series. Time includes reading and checking the file on every run (`timed`).
internal suspend fun LocalModel.phoneCheck(root: File, power: String = ""): PhoneResult =
    sample(root, kotlinx.coroutines.currentCoroutineContext(), false, false, power)

internal suspend fun LocalModel.compareRuns(root: File, power: () -> String = { "" },
                                            safe: () -> Boolean): List<PhoneResult> {
    val task = kotlinx.coroutines.currentCoroutineContext()
    val results = mutableListOf<PhoneResult>()
    NativeCpu.trial {
        repeat(3) { index ->
            task.ensureActive()
            if (!safe()) throw MemoryPressure()
            check(NativeCpu.retained() == (index > 0))
            results += sample(root, task, true, index > 0, power())
        }
    }
    return results
}

internal class MemoryPressure : IllegalStateException()

private fun LocalModel.sample(root: File, task: kotlin.coroutines.CoroutineContext, trial: Boolean,
                              warm: Boolean, power: String): PhoneResult {
    fun now() = System.nanoTime() / 1_000_000L
    val clock = ResponseClock(now())
    var peak = 0L
    // The speed test stays plain greedy decoding, so its timings compare across builds.
    val reply = runVerified(root, ReplyOptions(repetition = Repetition.Off), emptyList(), CHECK_QUESTION, 48, task, trial,
        timed = true) {
        clock.observe(it, now())
        peak = maxOf(peak, NativeCpu.residentBytes())
    }
    return clock.finish(reply.usable(48, false), now()).copy(warm = warm, peakBytes = peak, stop = reply.stop, power = power)
}
