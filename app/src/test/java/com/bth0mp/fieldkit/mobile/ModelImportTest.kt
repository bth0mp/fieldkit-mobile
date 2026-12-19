package com.bth0mp.fieldkit.mobile

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelImportTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = ggufChat.first()

    private fun LocalModel.importGguf(root: File, open: () -> java.io.InputStream, progress: (Long) -> Unit) =
        importGguf(root, open, { root.usableSpace }, progress)

    @Test fun onlyAnExactCatalogEntryCanOpenTheSource() {
        var opened = false
        val forged = model.copy(file = "../wrong.gguf")
        val failure = runCatching {
            forged.importGguf(folder.root, { opened = true; "GGUF".byteInputStream() }) {}
        }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertFalse(opened)
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test fun installedAndPausedFilesAreNeverOverwritten() {
        for (existing in listOf(model.location(folder.root), model.partial(folder.root))) {
            existing.writeText("keep")
            val result = runCatching { model.importGguf(folder.root, { fail("opened"); error("unexpected") }) {} }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals("keep", existing.readText())
            assertTrue(existing.delete())
        }
    }

    @Test fun interruptedStageIsReclaimedButLiveCopyIsNot() {
        val old = File(folder.root, "chat-gguf.importing")
        old.writeText("interrupted")
        clearInterruptedImport(folder.root)
        assertFalse(old.exists())
        val result = runCatching {
            model.importGguf(folder.root, { "GGUFshort".byteInputStream() }) {
                if (it > 0) {
                    clearInterruptedImport(folder.root)
                    assertTrue(old.isFile)
                    throw kotlinx.coroutines.CancellationException()
                }
            }
        }
        assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test fun lowStorageStopsBeforeOpeningAndDuringCopy() {
        for (allowedChecks in 0..1) {
            var checks = 0
            var opened = false
            val result = runCatching {
                model.importGguf(folder.root, { opened = true; "GGUFshort".byteInputStream() },
                    { if (checks++ < allowedChecks) Long.MAX_VALUE else STORAGE_RESERVE }) {}
            }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(allowedChecks > 0, opened)
            assertTrue(folder.root.list()!!.isEmpty())
        }
    }

    @Test fun unreadableWrongAndTruncatedSourcesLeaveNoFiles() {
        val inputs = listOf({ throw SecurityException() }, { "oops".byteInputStream() }, { "GGUF".byteInputStream() })
        for (open in inputs) {
            assertTrue(runCatching { model.importGguf(folder.root, open) {} }.isFailure)
            assertTrue(folder.root.list()!!.isEmpty())
        }
    }

    @Test fun rejectsExtraBytesChangedDigestAndCancellationAtCommit() {
        val fixtures = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(fixtures)
        val source = File(fixtures, model.file)
        val extra = runCatching {
            model.importGguf(folder.root, { java.io.SequenceInputStream(source.inputStream(), "x".byteInputStream()) }) {}
        }
        assertTrue(extra.exceptionOrNull() is IllegalArgumentException)
        val changed = runCatching {
            model.importGguf(folder.root, {
                val input = source.inputStream()
                input.channel.position(5)
                java.io.SequenceInputStream("GGUF!".byteInputStream(), input)
            }) {}
        }
        assertTrue(changed.exceptionOrNull() is IllegalArgumentException)
        var complete = false
        val cancelled = runCatching {
            model.importGguf(folder.root, { source.inputStream() }) {
                if (complete) throw kotlinx.coroutines.CancellationException()
                complete = it == model.size
            }
        }
        assertTrue(cancelled.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertTrue(folder.root.list()!!.isEmpty())
    }

    @Test fun pinnedFileImportsIntoTheNormalCatalogAndRuns() {
        val fixtures = System.getenv("FIELDKIT_GGUF_FIXTURES")
        org.junit.Assume.assumeNotNull(fixtures)
        val source = File(fixtures, model.file)
        var copied = 0L
        model.importGguf(folder.root, { source.inputStream() }) { copied = it }
        assertEquals(model.size, copied)
        assertEquals(model.size, source.length())
        val saved = catalog.single { it.location(folder.root).isFile }
        assertEquals(model, saved)
        val reply = runBlocking { saved.phoneCheck(folder.root) }
        assertTrue(reply.answer.contains("Paris"))
        println("Verified imported ${model.name}: ${reply.answer}")
    }
}
