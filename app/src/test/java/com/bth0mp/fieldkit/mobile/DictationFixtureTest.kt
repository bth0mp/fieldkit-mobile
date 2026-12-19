package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

// Runs the pinned speech model on a public recording. FIELDKIT_VOICE_FIXTURES names a folder that holds the
// model under its original name and jfk.wav (16 kHz, one channel, from the whisper.cpp samples).
class DictationFixtureTest {
    private fun clip(file: File): ShortArray {
        val data = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        check(data.getInt(0) == 0x46464952 && data.getInt(8) == 0x45564157) // RIFF, WAVE
        var at = 12
        while (true) {
            val size = data.getInt(at + 4)
            if (data.getInt(at) == 0x61746164) return ShortArray(size / 2) { data.getShort(at + 8 + it * 2) } // data
            at += 8 + size + (size and 1)
        }
    }

    @Test fun aNamedLanguageGivesTheSameWordsAsDetection() {
        val folder = System.getenv("FIELDKIT_VOICE_FIXTURES")
        assumeNotNull(folder)
        val model = File(folder, voiceModel.file).absolutePath
        val pcm = clip(File(folder, "jfk.wav"))
        assertTrue(audible(pcm))
        fun hear(language: String): Pair<String, Long> {
            val start = System.nanoTime()
            val text = NativeCpu.transcribe(model, pcm, language) { false }.decodeToString().trim()
            return text to (System.nanoTime() - start) / 1_000_000
        }
        hear("en") // the first run also reads the file from storage
        val named = hear("en")
        val detected = hear("auto")
        val unknown = hear("not a language")
        println("DICTATION named=${named.second} ms detected=${detected.second} ms unknown=${unknown.second} ms · ${named.first}")
        for (heard in listOf(named, detected, unknown))
            assertTrue(heard.first, heard.first.contains("ask not what your country can do for you", ignoreCase = true))
    }
}
