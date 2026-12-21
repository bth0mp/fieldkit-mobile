package com.bth0mp.fieldkit.mobile

import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadResumeTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = catalog.first { it.file.endsWith(".litertlm") }.copy(size = 3L,
        sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private val root get() = folder.root
    private val part get() = model.partial(root)
    private val target get() = model.location(root)

    @Test fun disconnectThenResume() {
        val broken = object : InputStream() {
            var first = true
            override fun read(): Int = if (first) { first = false; 'a'.code } else throw IOException()
        }
        assertThrows(IOException::class.java) {
            model.transfer(root, {}) { DownloadResponse(200, null, broken) }
        }
        assertEquals("a", part.readText())
        assertFalse(target.exists())
        val steps = mutableListOf<Long>()
        model.transfer(root, { steps.add(it) }) { range ->
            assertEquals("bytes=1-", range)
            DownloadResponse(206, "bytes 1-2/3", "bc".byteInputStream())
        }
        assertEquals(1L, steps.first())
        assertEquals(3L, steps.last())
        assertEquals("abc", target.readText())
        assertFalse(part.exists())
    }

    @Test fun invalidResponsesLeavePrefixUntouched() {
        part.writeText("a")
        val valid = "bytes 1-2/3"
        val invalid = listOf(null, "bytes 0-2/3", "bytes 1-1/3", "bytes 1-2/4", "bytes 1-2/*", "$valid, $valid")
        for (reply in invalid.map { DownloadResponse(206, it, "bc".byteInputStream()) } + listOf(
            DownloadResponse(206, valid, "bc".byteInputStream(), 1),
            DownloadResponse(206, valid, "bc".byteInputStream(), encoding = "gzip"),
            DownloadResponse(200, null, "bc".byteInputStream(), 2),
            DownloadResponse(416, null, "".byteInputStream())
        )) {
            assertThrows(RuntimeException::class.java) { model.transfer(root, {}) { reply } }
            assertEquals("a", part.readText())
            assertFalse(target.exists())
        }
    }

    @Test fun emptyRestartDoesNotEraseProgress() {
        part.writeText("ab")
        assertThrows(IllegalStateException::class.java) {
            model.transfer(root, {}) { DownloadResponse(200, null, "".byteInputStream()) }
        }
        assertEquals("ab", part.readText())
    }

    @Test fun pauseMidTransferKeepsBytes() {
        assertThrows(CancellationException::class.java) {
            model.transfer(root, { if (it == 2L) throw CancellationException() }) {
                DownloadResponse(200, null, "ab".byteInputStream())
            }
        }
        assertEquals("ab", part.readText())
        assertFalse(target.exists())
    }

    @Test fun ignoredRangeRestartsFromZero() {
        part.writeText("x")
        val steps = mutableListOf<Long>()
        model.transfer(root, { steps.add(it) }) {
            assertEquals("bytes=1-", it)
            DownloadResponse(200, null, "abc".byteInputStream(), 3)
        }
        assertTrue(steps.contains(0L))
        assertEquals("abc", target.readText())
    }

    @Test fun corruptPrefixFailsWholeFileHash() {
        part.writeText("x")
        assertThrows(IllegalArgumentException::class.java) {
            model.transfer(root, {}) { DownloadResponse(206, "bytes 1-2/3", "bc".byteInputStream()) }
        }
        assertFalse(target.exists())
        assertFalse(part.exists())
    }

    @Test fun checksumFailureIsItsOwnOutcomeAndRemovesTheFile() {
        part.writeText("x")
        val failure = assertThrows(ChecksumFailure::class.java) {
            model.transfer(root, {}) { DownloadResponse(206, "bytes 1-2/3", "bc".byteInputStream()) }
        }
        assertTrue(failure.message!!.contains("Verification failed"))
        assertTrue(failure.message!!.contains("was removed"))
        assertTrue(failure.message!!.contains("downloaded again"))
        assertFalse(target.exists())
        assertFalse(part.exists())
    }

    // The message must not say "removed" about a file that is still there.
    @Test fun aBadFileThatCannotBeRemovedIsNamedAsStillThere() {
        val stuck = ChecksumFailure("Test model", removed = false).message!!
        assertTrue(stuck.contains("Verification failed"))
        assertTrue(stuck.contains("could not be removed"))
        assertFalse(stuck.contains("was removed"))
        assertTrue(ChecksumFailure("Test model", removed = true).message!!.contains("was removed"))
    }

    @Test fun lostConnectionKeepsTheResumablePartAndIsNotAChecksumFailure() {
        val broken = object : InputStream() {
            var first = true
            override fun read(): Int = if (first) { first = false; 'a'.code } else throw IOException("reset")
        }
        val failure = assertThrows(IOException::class.java) {
            model.transfer(root, {}) { DownloadResponse(200, null, broken) }
        }
        assertFalse(failure is ChecksumFailure)
        assertEquals("a", part.readText())
    }

    @Test fun shortBodyRetainedButOverrunRejected() {
        assertThrows(IllegalStateException::class.java) {
            model.transfer(root, {}) { DownloadResponse(200, null, "ab".byteInputStream()) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            model.transfer(root, {}) { DownloadResponse(206, "bytes 2-2/3", "cd".byteInputStream()) }
        }
        assertEquals("ab", part.readText())
        assertFalse(target.exists())
        assertTrue(model.discardPartial(root))
        assertFalse(part.exists())
    }

    @Test fun cancellationAfterWriteCanVerifyWithoutNetwork() {
        assertThrows(CancellationException::class.java) {
            model.transfer(root, { if (it == 3L) throw CancellationException() }) {
                assertNull(it)
                DownloadResponse(200, null, "abc".byteInputStream())
            }
        }
        assertFalse(target.exists())
        assertEquals("abc", part.readText())
        model.transfer(root, {}) { error("No request needed") }
        assertEquals("abc", target.readText())
    }

    @Test fun batchBudgetsOnlyMissingBytesOnce() {
        val other = catalog.last()
        val phone = Capacity(0, 0, STORAGE_RESERVE + 5, false,
            mapOf(model.key to 1L, other.key to other.size - 2))
        val files = listOf(model, model, other, pictureModel)
        val installed = setOf(pictureModel.sha)
        val plan = phone.plan(files, installed)
        assertEquals(4L, plan.bytes)
        assertTrue(plan.ready)
        assertFalse(phone.copy(disk = phone.disk - 1).plan(files, installed).ready)
        assertFalse(phone.copy(partials = emptyMap()).fit(other).allowed)
    }
}
