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
        assertEquals(VoiceStep.Review, turns.transcript(id, true, sendNow = false))
        assertNull(turns.transcript(id, true, sendNow = false))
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
            assertEquals(VoiceStep.Thinking, turns.transcript(id, true, sendNow = true))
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
            if (stage >= 2) turns.transcript(old, true, sendNow = true)
            if (stage >= 3) turns.reply(old)
            turns.interrupt()
            val fresh = turns.listen()!!
            assertFalse(turns.decode(old))
            assertTrue(turns.decode(fresh))
            assertNull(turns.transcript(old, true, sendNow = true))
            assertFalse(turns.confirm(old))
            assertFalse(turns.reply(old))
            assertFalse(turns.done(old))
            assertNull(turns.transcript(fresh, false, sendNow = true))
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
        assertTrue(endpoint.paused)
    }

    @Test fun lateToggleCannotBypassReviewAndStoppedPlaybackCannotRearm() {
        val turns = VoiceTurns()
        val review = turns.listen()!!
        turns.automatic = true
        turns.decode(review)
        assertEquals(VoiceStep.Review, turns.transcript(review, true, sendNow = true))
        turns.interrupt()
        turns.automatic = true
        val auto = turns.listen()!!
        turns.decode(auto)
        turns.transcript(auto, true, sendNow = true)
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

    @Test fun handsFreeSendsOnlyAClipThatEndedAtAPauseWithTwoWords() {
        assertTrue(sendsAutomatically(paused = true, transcript = "two words"))
        assertFalse(sendsAutomatically(paused = false, transcript = "a clip that ran to the limit"))
        assertFalse(sendsAutomatically(paused = true, transcript = "S."))
        assertFalse(sendsAutomatically(paused = true, transcript = "   "))
    }

    @Test fun clipThatHitTheLimitOrIsTooShortIsShownForReviewNotSent() {
        val turns = VoiceTurns()
        turns.automatic = true
        val long = turns.listen()!!
        turns.decode(long)
        assertEquals(VoiceStep.Review, turns.transcript(long, true, sendNow = sendsAutomatically(paused = false, transcript = "a long clip with many words")))
        assertTrue(turns.confirm(long))
        assertTrue(turns.reply(long))
        assertTrue(turns.done(long))
        val short = turns.listen()!!
        turns.decode(short)
        assertEquals(VoiceStep.Review, turns.transcript(short, true, sendNow = sendsAutomatically(paused = true, transcript = "S.")))
    }

    @Test fun microphoneStaysClosedWhileAReplyIsRead() {
        val turns = VoiceTurns()
        turns.automatic = true
        val id = turns.listen()!!
        turns.decode(id)
        turns.transcript(id, true, sendNow = true)
        turns.reply(id)
        assertNull(turns.listen())
        assertTrue(turns.done(id))
        assertNotNull(turns.listen())
    }

    @Test fun handsFreeStopsAfterThreeAutomaticTurnsInARow() {
        assertEquals(3, HANDS_FREE_TURNS)
        assertTrue(handsFreeContinues(automatic = true, aloud = true, sentInRow = 2))
        assertFalse(handsFreeContinues(automatic = true, aloud = true, sentInRow = 3))
        assertFalse(handsFreeContinues(automatic = true, aloud = false, sentInRow = 0))
        assertFalse(handsFreeContinues(automatic = false, aloud = true, sentInRow = 0))
    }

    @Test fun thirdAutomaticTurnIsTheLastOne() {
        val turns = VoiceTurns()
        turns.automatic = true
        repeat(3) {
            val id = turns.listen()!!
            assertTrue(turns.decode(id))
            assertEquals(VoiceStep.Thinking, turns.transcript(id, true, sendNow = true))
            assertTrue(turns.reply(id))
            assertTrue(turns.done(id))
        }
        assertEquals(3, turns.sentInRow)
        assertFalse(handsFreeContinues(turns.automatic, aloud = true, sentInRow = turns.sentInRow))
    }
}
