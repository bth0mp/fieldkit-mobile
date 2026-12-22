package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KitPreparationTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root
    private val queue get() = PreparationQueue(root)

    @Test fun interruptedBatchKeepsExactOrderAndIndexEdition() {
        val a = ggufChat.first()
        val b = catalog.first { it.sha != a.sha }
        assertNotEquals(a.key, b.key)
        queue.enqueue(listOf(a, b, a))
        queue.index("copy:manual.zim", "abc")
        assertEquals(listOf(a, b), queue.models())
        queue.finish(a)
        assertEquals(listOf(b), queue.models())
        assertThrows(IllegalStateException::class.java) { queue.index("copy:manual.zim", "def") }
        assertEquals("abc", queue.indexes()["copy:manual.zim"])
        queue.forgetIndex("copy:manual.zim")
        assertTrue(queue.indexes().isEmpty())
        assertEquals(listOf(b), queue.models())
    }

    @Test fun aRemovedFileLeavesNoRequestThatBlocksALaterEdition() {
        queue.index("copy:wiki.zim", "old")
        queue.forgetRemoved("copy:wiki.zim")
        queue.index("copy:wiki.zim", "new")
        assertEquals("new", queue.indexes()["copy:wiki.zim"])
        java.io.File(root, "preparation-v1").writeText("damaged")
        queue.forgetRemoved("copy:wiki.zim") // does not block the removal
    }

    @Test fun interruptedWriteAndInvalidInputPreservePriorQueue() {
        val a = ggufChat.first()
        queue.enqueue(listOf(a))
        assertThrows(IllegalArgumentException::class.java) { queue.enqueue(listOf(a.copy(repo = "../invalid"))) }
        assertEquals(listOf(a), queue.models())
        val record = folder.newFile("atomic")
        record.publishRecord { writeUTF("original") }
        assertThrows(CancellationException::class.java) {
            record.publishRecord { writeUTF("partial"); throw CancellationException() }
        }
        assertEquals("original", record.record { readUTF() })
    }

    @Test fun pinnedPrefixCannotBeMixedWithChangedRevision() {
        val model = catalog.first().copy(size = 3, sha = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        model.pinTransfer(root)
        assertThrows(CancellationException::class.java) {
            model.transfer(root, { if (it == 1L) throw CancellationException() }) {
                DownloadResponse(200, null, "a".byteInputStream())
            }
        }
        val changed = model.copy(revision = "1".repeat(40))
        assertThrows(IllegalStateException::class.java) { model.copy(size = 4).pinTransfer(root) }
        assertThrows(IllegalStateException::class.java) { changed.pinTransfer(root) }
        assertEquals("a", model.partial(root).readText())
        model.pinTransfer(root)
        model.transfer(root, {}) { range ->
            assertEquals("bytes=1-", range)
            DownloadResponse(206, "bytes 1-2/3", "bc".byteInputStream())
        }
        assertEquals("abc", model.location(root).readText())
    }
}
