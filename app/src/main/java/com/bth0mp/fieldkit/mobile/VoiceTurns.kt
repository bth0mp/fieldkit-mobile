package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

internal enum class VoiceStep { Idle, Recording, Processing, Review, Thinking, Speaking, Muted, Ended }

// Main thread only. Every asynchronous continuation must present its original ticket.
internal class VoiceTurns {
    var step by mutableStateOf(VoiceStep.Idle)
        private set
    private var handsFree by mutableStateOf(false)
    var automatic: Boolean
        get() = handsFree
        set(value) { if (!value || step == VoiceStep.Idle) handsFree = value }
    var ticket = 0L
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
    fun transcript(id: Long, eligible: Boolean): VoiceStep? {
        val next = if (automatic) VoiceStep.Thinking else VoiceStep.Review
        return if (eligible && advance(id, VoiceStep.Processing, next)) next else null
    }
    fun confirm(id: Long) = advance(id, VoiceStep.Review, VoiceStep.Thinking)
    fun reply(id: Long) = advance(id, VoiceStep.Thinking, VoiceStep.Speaking)
    fun done(id: Long, completed: Boolean = true): Boolean {
        if (!advance(id, VoiceStep.Speaking, VoiceStep.Idle)) return false
        if (!completed) interrupt()
        return automatic
    }

    fun interrupt() {
        ticket++
        automatic = false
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
    val hasSpeech get() = speech >= 6400
    fun add(samples: ShortArray, start: Int, count: Int): Boolean {
        var energy = 0L
        for (i in start until start + count) energy += kotlin.math.abs(samples[i].toInt())
        if (energy > count * 120L) {
            speech += count
            quiet = 0
        } else quiet += count
        return hasSpeech && quiet >= 19200
    }
}
