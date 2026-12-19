package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class VoiceTurnsTest {
    @Test fun everyPossibleSpeechRecipientRequiresConsentEvenIfTheDefaultDidNotChange() {
        val alone = speechRecipients("one", listOf("one"))!!
        val both = speechRecipients("one", listOf("two", "one", "one"))!!
        assertEquals(setOf("one", "two"), both.packages)
        assertTrue(both.disclosure.contains("one") && both.disclosure.contains("two"))
        assertTrue(both.permits(both, "one", listOf("one", "two")))
        assertFalse(alone.permits(both, "one", listOf("one", "two")))
        assertFalse(alone.permits(alone, "one", listOf("one", "two")))
        assertFalse(both.permits(both, "two", listOf("one", "two")))
        assertFalse(both.permits(null, "one", listOf("one", "two")))
        assertNull(speechRecipients(null, listOf("one")))
        assertNull(speechRecipients("one", listOf("two")))
        assertNull(speechRecipients("one", emptyList()))
    }

    @Test fun reviewNeverSendsAndCannotReuseATranscript() {
        val turns = VoiceTurns()
        val id = turns.listen()!!
        assertTrue(turns.decode(id))
        assertEquals(VoiceStep.Review, turns.transcript(id, true))
        assertNull(turns.transcript(id, true))
        assertNull(turns.listen())
        assertTrue(turns.confirm(id))
        assertFalse(turns.confirm(id))
        assertTrue(turns.reply(id))
        assertNull(turns.listen())
        assertFalse(turns.done(id))
        assertNotNull(turns.listen())
    }

    @Test fun automaticTurnsOnlyAfterSuccessfulPlaybackInThisSession() {
        val turns = VoiceTurns()
        turns.automatic = true
        repeat(3) {
            val id = turns.listen()!!
            assertTrue(turns.decode(id))
            assertEquals(VoiceStep.Thinking, turns.transcript(id, true))
            assertNull(turns.listen())
            assertTrue(turns.reply(id))
            assertNull(turns.listen())
            assertTrue(turns.done(id))
            assertFalse(turns.done(id))
        }
        turns.interrupt()
        assertFalse(turns.automatic)
        assertFalse(VoiceTurns().automatic)
    }

    @Test fun interruptionAtAnyStageInvalidatesEvenAfterANewStart() {
        repeat(4) { stage ->
            val turns = VoiceTurns()
            turns.automatic = true
            val old = turns.listen()!!
            if (stage >= 1) turns.decode(old)
            if (stage >= 2) turns.transcript(old, true)
            if (stage >= 3) turns.reply(old)
            turns.interrupt()
            val fresh = turns.listen()!!
            assertFalse(turns.decode(old))
            assertTrue(turns.decode(fresh))
            assertNull(turns.transcript(old, true))
            assertFalse(turns.confirm(old))
            assertFalse(turns.reply(old))
            assertFalse(turns.done(old))
            assertNull(turns.transcript(fresh, false))
        }
    }

    @Test fun mutedOrEndedCannotRecordAndUnmuteDoesNotEnableAuto() {
        val turns = VoiceTurns()
        turns.automatic = true
        val id = turns.listen()!!
        turns.mute(true)
        assertFalse(turns.decode(id))
        assertNull(turns.listen())
        turns.mute(false)
        assertEquals(VoiceStep.Idle, turns.step)
        assertFalse(turns.automatic)
        turns.end()
        turns.mute(false)
        assertNull(turns.listen())
    }

    @Test fun endpointRequiresSpeechThenSustainedQuiet() {
        val endpoint = VoiceEndpoint()
        val quiet = ShortArray(1600)
        val loud = ShortArray(1600) { 1800 }
        repeat(20) { assertFalse(endpoint.add(quiet, 0, quiet.size)) }
        repeat(6) { assertFalse(endpoint.add(loud, 0, loud.size)) }
        repeat(6) { assertFalse(endpoint.add(quiet, 0, quiet.size)) }
        assertFalse(endpoint.add(loud, 0, loud.size))
        assertTrue((1..20).any { endpoint.add(quiet, 0, quiet.size) })
    }

    @Test fun lateToggleCannotBypassReviewAndStoppedPlaybackCannotRearm() {
        val turns = VoiceTurns()
        val review = turns.listen()!!
        turns.automatic = true
        turns.decode(review)
        assertEquals(VoiceStep.Review, turns.transcript(review, true))
        turns.interrupt()
        turns.automatic = true
        val auto = turns.listen()!!
        turns.decode(auto)
        turns.transcript(auto, true)
        turns.reply(auto)
        assertFalse(turns.done(auto, completed = false))
        assertFalse(turns.automatic)
        assertFalse(turns.done(auto))
    }

    @Test fun isolatedNoiseAtRecordingLimitIsNotAnAutomaticTurn() {
        val endpoint = VoiceEndpoint()
        val spike = ShortArray(1600) { 900 }
        endpoint.add(spike, 0, spike.size)
        repeat(299) { endpoint.add(ShortArray(1600), 0, 1600) }
        assertFalse(endpoint.hasSpeech)
    }

    @Test fun noEngineAndEngineSwitchFailClosed() {
        assertFalse(sameSpeechEngine(null, null))
        assertFalse(sameSpeechEngine("", ""))
        assertFalse(sameSpeechEngine("one", "two"))
        assertTrue(sameSpeechEngine("one", "one"))
    }
}