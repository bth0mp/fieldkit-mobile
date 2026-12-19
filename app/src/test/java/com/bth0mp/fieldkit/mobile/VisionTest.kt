package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class VisionTest {
    private val phone = Capacity(4_000_000_000, 2_000_000_000, 1_000_000_000, false)

    @Test fun onlyThePinnedPairIsAcceptedAndNeverAsChat() {
        assertEquals(2, visionFiles.map { it.key }.distinct().size)
        for (part in visionFiles) {
            assertTrue(part.key.endsWith(".gguf") && phone.fit(part).allowed)
            assertFalse(part.isGgufChat() || part in catalog || part == pictureModel)
            assertFalse(phone.fit(part.copy(sha = "a".repeat(64))).allowed)
            assertTrue(part.accepts(BrowseFilter.Vision, false, phone.fit(part)))
        }
        assertFalse(phone.copy(low = true).visionFit(emptySet()).allowed)
    }

    @Test fun oneOptionalChoicePlansBothPartsAndResumesEither() {
        val (first, second) = visionFiles
        assertEquals(listOf(first), setupOptions(null, emptySet()).filter { it in visionFiles })
        assertFalse(first in phone.bundle(emptySet()))
        assertEquals(visionFiles, phone.plan(listOf(first), emptySet()).files)
        val both = visionFiles.sumOf { it.size }
        val tight = phone.copy(disk = both + STORAGE_RESERVE)
        assertFalse(tight.visionFit(emptySet()).allowed)
        for (saved in visionFiles) {
            val installed = setOf(saved.sha)
            val other = visionFiles.single { it != saved }
            val partial = tight.copy(partials = mapOf(other.key to 123L))
            assertTrue(first in setupOptions(null, installed))
            assertEquals(DownloadPlan(listOf(other), true, other.size - 123), partial.plan(listOf(first), installed))
        }
        assertFalse(first in setupOptions(null, setOf(first.sha, second.sha)))
    }

    @Test fun boundedDecodeAndSafeQuestion() {
        assertEquals(1, photoSample(256, 256))
        assertEquals(4, photoSample(4032, 3024))
        assertEquals(1, photoSample(720, 480))
        assertEquals(512 to 341, photoSize(720, 480))
        assertEquals(341 to 512, photoSize(480, 720))
        assertEquals(256 to 160, photoSize(256, 160))
        assertEquals(512 to 384, photoSize(1008, 756))
        for (width in listOf(0, -1, 9000, Int.MAX_VALUE))
            assertTrue(runCatching { photoSample(width, 200) }.isFailure)
        assertTrue(runCatching { photoSample(8192, 1) }.isFailure)
        assertTrue(runCatching { photoQuestion(" ") }.isFailure)
        assertTrue(runCatching { photoQuestion("a".repeat(361)) }.isFailure)
        val text = photoQuestion("<__media__>\u0000 café?").decodeToString()
        assertTrue('<' !in text && '\u0000' !in text && text.endsWith("café?"))
    }

    // A photo answer stops at 96 tokens. The reader is told when that cut it.
    @Test fun aPhotoAnswerCutAtTheLimitSaysSo() {
        assertEquals("A red barn.", Generated("A red barn.", ReplyStop.Complete).photoAnswer())
        val cut = Generated("A red barn beside a", ReplyStop.Length).photoAnswer()
        assertTrue(cut.startsWith("A red barn beside a\n\n"))
        assertTrue(cut.contains("Cut off at the length limit"))
    }

    @Test fun checksumBeforePhotoInference() {
        val dir = java.nio.file.Files.createTempDirectory("vision-check").toFile()
        try {
            val rgb = ByteArray(256 * 256 * 3) { if (it % 3 == 1) -1 else 0 }
            fun describe() = kotlinx.coroutines.runBlocking {
                describePhoto(dir, rgb, 256, 256, "What is the main color of this image?")
            }
            assertTrue(runCatching { describe() }.exceptionOrNull() is IllegalStateException)
            val fixtures = System.getenv("FIELDKIT_VISION_FIXTURES")
            org.junit.Assume.assumeNotNull(fixtures)
            visionFiles.forEach { java.io.File(fixtures, it.file).copyTo(it.location(dir)) }
            val reply = describe()
            val text = reply.text
            println("SmolVLM: $text (${reply.stop})")
            assertTrue(text.contains("green", ignoreCase = true))
            java.io.RandomAccessFile(visionFiles.last().location(dir), "rw").use { it.writeByte(0) }
            assertTrue(runCatching { describe() }.exceptionOrNull() is IllegalStateException)
        } finally { dir.deleteRecursively() }
    }
}
