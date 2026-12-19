package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

internal enum class VoiceStep { Idle, Recording, Processing, Review, Thinking, Speaking, Muted, Ended }

internal const val HANDS_FREE_TURNS = 3

// Automatic sends need a pause and at least two words. A clip cut at the limit or with one word is reviewed.
internal fun sendsAutomatically(paused: Boolean, transcript: String) =
    paused && transcript.trim().split(Regex("\\s+")).count { it.isNotEmpty() } >= 2

internal fun handsFreeContinues(automatic: Boolean, aloud: Boolean, sentInRow: Int) =
    automatic && aloud && sentInRow < HANDS_FREE_TURNS

// Main thread only. Every asynchronous continuation must present its original ticket.
internal class VoiceTurns {
    var step by mutableStateOf(VoiceStep.Idle)
        private set
    private var handsFree by mutableStateOf(false)
    var automatic: Boolean
        get() = handsFree
        set(value) { if (!value || step == VoiceStep.Idle) { handsFree = value; if (value) sentInRow = 0 } }
    var ticket = 0L
        private set
    var sentInRow = 0
        private set

    fun listen(): Long? {
        if (step != VoiceStep.Idle) return null
        step = VoiceStep.Recording
        return ++ticket
    }

    private fun advance(id: Long, from: VoiceStep, to: VoiceStep): Boolean {
        if (id != ticket || step != from) return false
        step = to
        return true
    }

    fun decode(id: Long) = advance(id, VoiceStep.Recording, VoiceStep.Processing)
    // A clip goes straight to the model only when hands-free allows it and the clip ended at a pause.
    fun transcript(id: Long, eligible: Boolean, sendNow: Boolean): VoiceStep? {
        val next = if (automatic && sendNow) VoiceStep.Thinking else VoiceStep.Review
        if (!eligible || !advance(id, VoiceStep.Processing, next)) return null
        if (next == VoiceStep.Thinking) sentInRow++
        return next
    }
    fun confirm(id: Long) = advance(id, VoiceStep.Review, VoiceStep.Thinking).also { if (it) sentInRow = 0 }
    fun reply(id: Long) = advance(id, VoiceStep.Thinking, VoiceStep.Speaking)
    fun done(id: Long, completed: Boolean = true): Boolean {
        if (!advance(id, VoiceStep.Speaking, VoiceStep.Idle)) return false
        if (!completed) interrupt()
        return automatic
    }

    fun interrupt() {
        ticket++
        automatic = false
        sentInRow = 0
        if (step != VoiceStep.Ended && step != VoiceStep.Muted) step = VoiceStep.Idle
    }
    fun mute(value: Boolean) {
        if (step == VoiceStep.Ended) return
        interrupt()
        step = if (value) VoiceStep.Muted else VoiceStep.Idle
    }
    fun end() { interrupt(); step = VoiceStep.Ended }
}

// Sample counts rather than read counts: nonblocking AudioRecord can return short buffers.
internal class VoiceEndpoint {
    private var speech = 0
    private var quiet = 0
    var paused = false
        private set
    val hasSpeech get() = speech >= 6400
    fun add(samples: ShortArray, start: Int, count: Int): Boolean {
        var energy = 0L
        for (i in start until start + count) energy += kotlin.math.abs(samples[i].toInt())
        if (energy > count * 120L) {
            speech += count
            quiet = 0
        } else quiet += count
        paused = hasSpeech && quiet >= 19200
        return paused
    }
}
