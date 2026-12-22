package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class SpeechTest {
    @Test fun rejectsConflictingNetworkFeatureEvenWhenVoiceReportsOffline() {
        val voice = SpeechVoice(Locale.US, network = false)
        assertFalse(voice.usable(Locale.US, 2, setOf("networkTts")))
        assertFalse(voice.usable(Locale.US, 2, setOf("notInstalled")))
        assertTrue(voice.usable(Locale.US, 2, setOf("embeddedTts")))
    }

    @Test fun longAnswersStayBoundedWithoutSplittingSurrogatePairs() {
        val text = "abc😀" + "x".repeat(8100) + " end"
        val chunks = speechChunks(text, 4).toList()
        assertEquals(text, chunks.joinToString(""))
        assertTrue(chunks.all { it.length in 1..4 && !it.last().isHighSurrogate() })
        assertTrue(speechChunks(text, 4000).all { it.length <= 3000 })
        assertTrue(speechChunks(" \n", 4).none())
    }

    @Test fun everyChunkGetsMoreTimeThanSlowSpeechNeeds() {
        val chunks = speechChunks("word ".repeat(3000), 4000).toList()
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { speechAllowance(it.length) > it.length * 1000L / 5 })
    }

    @Test fun onlyMatchingCompletionAdvancesAndStopInvalidatesCallbacks() {
        val playback = SpeechPlayback(sequenceOf("first", "second", "third"))
        assertEquals("first", playback.next(null))
        val id = playback.id
        assertNull(playback.next("wrong"))
        assertEquals("second", playback.next(id))
        assertNull(playback.next(id))
        val second = playback.id
        playback.stop()
        assertNull(playback.next(second))
        val pending = SpeechPlayback(sequenceOf("late init"))
        pending.stop()
        assertNull(pending.next(null))
    }

    @Test fun requiresInstalledOfflineVoiceInRequestedLanguage() {
        val local = SpeechVoice(Locale.US, network = false)
        assertTrue(local.usable(Locale.UK, 0))
        assertFalse(local.copy(network = true).usable(Locale.US, 2))
        assertFalse(local.usable(Locale.FRENCH, 2))
        assertFalse(local.usable(Locale.US, -1))
        assertFalse(local.usable(Locale.US, -2))
    }
}
