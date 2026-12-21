package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhoneCheckTest {
    @Test fun aTimingIsNotAnAccuracyPass() {
        val reply = "North answ Yak sacrific " + "North ".repeat(42)
        val check = PhoneResult(10017, 36382, reply)
        assertTrue(check.label.contains("Expected word missing: Paris"))
        assertTrue(check.label.contains("Repetitive output"))
        assertTrue(check.label.contains("36382 ms"))
        assertEquals(reply, check.answer)
        assertTrue(check.copy(answer = "Parisian.").label.contains("Expected word missing"))
        assertFalse(check.copy(answer = "It is PARIS.").label.contains("missing"))
        assertFalse(check.copy(answer = "It is PARIS.").label.contains("Repetitive"))
        assertTrue(check.copy(answer = "It is not Paris.").label.contains("Check the answer"))
    }

    @Test fun measuresFirstVisibleTextAndCompletionSeparately() {
        val clock = ResponseClock(10_000)
        clock.observe("  ", 10_100)
        clock.observe("The", 10_350)
        clock.observe("The answer", 10_900)
        val result = clock.finish("The answer", 11_700)
        assertEquals(350L, result.firstMs)
        assertEquals(1700L, result.totalMs)
        assertEquals("The answer", result.answer)
    }

    @Test fun onlyInstalledRunnableGgufCanBeMeasured() {
        val chat = ggufChat.first()
        assertTrue(chat.canMeasure(true, Fit("Likely fits")))
        assertFalse(chat.canMeasure(false, Fit("Likely fits")))
        assertFalse(chat.canMeasure(true, Fit("Low memory now", false)))
        for (model in listOf(voiceModel, pictureModel, chat.copy(file = "other.gguf"),
            catalog.first { it.file.endsWith(".litertlm") })) {
            assertFalse(model.canMeasure(true, Fit("Likely fits")))
        }
    }

    @Test fun noSuccessWithoutText() {
        val clock = ResponseClock(30)
        assertTrue(runCatching { clock.finish("  ", 100) }.isFailure)
        assertTrue(runCatching { clock.finish("unknown", 20) }.isFailure)
    }

    @Test fun eachPinnedModelHasASeparateCheck() {
        val keys = ggufChat.map { it.key }
        assertEquals(ggufChat.size, keys.toSet().size)
        // Opt in with trusted, checksum-pinned models in the development fixture directory.
        val fixtures = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(fixtures)
        for (model in ggufChat) {
            val dir = java.nio.file.Files.createTempDirectory("gguf-smoke").toFile()
            try {
                java.io.File(fixtures, model.file).copyTo(model.location(dir))
                val trial = runBlocking { tryReply(model, Fit("Likely fits"), true) { it.phoneCheck(dir) } }
                val result = (trial as ReplyTrial.Output).result
                assertTrue(result.answer.contains("Paris"))
                assertTrue(result.firstMs in 0..result.totalMs)
                println("${model.name}: ${result.label} · ${result.answer}")
            } finally { dir.deleteRecursively() }
        }
    }

    @Test fun anUnverifiedFileCannotStartInference() {
        val dir = java.nio.file.Files.createTempDirectory("phone-check").toFile()
        try {
            for (model in listOf(ggufChat.first(), voiceModel, pictureModel)) {
                model.location(dir).writeText("wrong")
                val failure = runCatching { runBlocking { model.phoneCheck(dir) } }.exceptionOrNull()
                assertTrue(failure is IllegalStateException)
            }
        } finally { dir.deleteRecursively() }
    }
}
