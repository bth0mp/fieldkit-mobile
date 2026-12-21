package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

class PreflightTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = LocalModel("Test", "local/test", "1", "test.litertlm", 3,
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")

    @Test fun sameLengthCorruptionRequiresReadingTheActiveFile() {
        val file = model.location(folder.root)
        file.writeText("abc")
        assertEquals(ModelCheck.Verified, checkModel(folder.root, model) {})
        file.writeText("abd")
        assertEquals(ModelCheck.Mismatch, checkModel(folder.root, model) {})
        file.writeText("ab")
        assertEquals(ModelCheck.WrongLength, checkModel(folder.root, model) { fail("Should skip hashing") })
        file.delete()
        assertEquals(ModelCheck.Unavailable, checkModel(folder.root, model) {})
    }

    // A model that passed its check is not read again for every reply while the file is unchanged.
    @Test fun aVerifiedFileIsReadOnceUntilItChanges() {
        val file = model.location(folder.root)
        file.writeText("abc")
        var read = 0
        assertEquals(ModelCheck.Verified, checkModelOnce(folder.root, model) { read++ })
        assertTrue(read > 0)
        assertEquals(ModelCheck.Verified, checkModelOnce(folder.root, model) { fail("Should not read the file again") })
        // The full check always reads.
        read = 0
        assertEquals(ModelCheck.Verified, checkModel(folder.root, model) { read++ })
        assertTrue(read > 0)
        // Same length, another time stamp: read again, and a failed check is not remembered.
        file.writeText("abd")
        file.setLastModified(file.lastModified() + 5000)
        assertEquals(ModelCheck.Mismatch, checkModelOnce(folder.root, model) {})
        read = 0
        assertEquals(ModelCheck.Mismatch, checkModelOnce(folder.root, model) { read++ })
        assertTrue(read > 0)
        file.writeText("abc")
        file.setLastModified(file.lastModified() + 5000)
        assertEquals(ModelCheck.Verified, checkModelOnce(folder.root, model) {})
        assertEquals(ModelCheck.Verified, checkModelOnce(folder.root, model) { fail("Should not read the file again") })
        file.writeText("ab")
        assertEquals(ModelCheck.WrongLength, checkModelOnce(folder.root, model) {})
        file.delete()
        assertEquals(ModelCheck.Unavailable, checkModelOnce(folder.root, model) {})
        // A file that comes back is checked again, even with its old time stamp.
        val stamp = System.currentTimeMillis() - 60_000
        file.writeText("abc")
        file.setLastModified(stamp)
        assertEquals(ModelCheck.Verified, checkModelOnce(folder.root, model) {})
        file.delete()
        assertEquals(ModelCheck.Unavailable, checkModelOnce(folder.root, model) {})
        file.writeText("abd")
        file.setLastModified(stamp)
        assertEquals(ModelCheck.Mismatch, checkModelOnce(folder.root, model) {})
    }

    // A timed run reads the file every time, so the timings of a first and a later run compare. A reply reads it once.
    @Test fun aTimedRunReadsTheFileEveryTime() {
        model.location(folder.root).writeText("abc")
        val before = modelReads.get()
        assertEquals(ModelCheck.Verified, verifyForRun(folder.root, model, timed = true) {})
        assertEquals(ModelCheck.Verified, verifyForRun(folder.root, model, timed = true) {})
        assertEquals(2, modelReads.get() - before)
        assertEquals(ModelCheck.Verified, verifyForRun(folder.root, model, timed = false) {})
        assertEquals(2, modelReads.get() - before)
    }

    @Test fun aCancelledCheckIsNotRemembered() {
        val bytes = ByteArray(512 * 1024)
        val large = model.copy(size = bytes.size.toLong())
        large.location(folder.root).writeBytes(bytes)
        assertThrows(CancellationException::class.java) { checkModelOnce(folder.root, large) { throw CancellationException() } }
        var read = 0
        assertEquals(ModelCheck.Mismatch, checkModelOnce(folder.root, large) { read++ })
        assertTrue(read > 0)
    }

    @Test fun cancellationEscapesBeforeTheFullModelIsRead() {
        val bytes = ByteArray(512 * 1024)
        model.location(folder.root).writeBytes(bytes)
        assertThrows(CancellationException::class.java) {
            checkModel(folder.root, model.copy(size = bytes.size.toLong())) {
                assertTrue(it in 1L until bytes.size.toLong())
                throw CancellationException()
            }
        }
    }

    @Test fun readsTextAndReopensBothArchiveKindsBeyondTheHeader() {
        val file = folder.newFile("test.zim")
        val data = ByteBuffer.allocate(192).order(ByteOrder.LITTLE_ENDIAN)
        data.putInt(0, 72173914).putShort(4, 6).putInt(24, 1).putInt(28, 1)
        data.putLong(32, 80).putLong(48, 88).putLong(56, 96)
        data.putLong(80, 112).putLong(88, 160)
        data.position(96)
        data.put("text/plain".toByteArray())
        data.put(115, 'C'.code.toByte()).put(128, 'A'.code.toByte())
        data.position(160)
        data.put(1).putInt(8).putInt(10).put("OK".toByteArray())
        file.writeBytes(data.array())
        val copy = ShelfSource(file.name, archive = { Archive(file) })
        var allowed = true
        val link = ShelfSource(file.name, archive = { Archive {
            if (!allowed) throw SecurityException()
            file.inputStream()
        } })
        assertTrue(readableSample(copy) {})
        assertTrue(readableSample(link) {})
        allowed = false
        assertFalse(readableSample(link) {})
        file.writeBytes(data.array().copyOf(166))
        assertFalse(readableSample(copy) {})
        val text = folder.newFile("guide.md")
        val source = ShelfSource(text.name, text = { text.readText() })
        assertFalse(readableSample(source) {})
        text.writeText("Trail map")
        assertTrue(readableSample(source) {})
        text.delete()
        assertFalse(readableSample(source) {})
        assertThrows(CancellationException::class.java) {
            readableSample(copy) { throw CancellationException() }
        }
    }
}
