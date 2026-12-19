package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.util.concurrent.CancellationException
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuidePublisherTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = folder.root

    @Test fun failedAndCancelledWritersLeaveNoPartialGuide() {
        val existing = File(root, "before.md").apply { writeText("original") }
        for (failure in listOf(IOException(), CancellationException())) {
            assertThrows(failure.javaClass) {
                publishGuide(root, "next.md") { temp ->
                    assertEquals("part", temp.extension)
                    temp.writeText("incomplete")
                    throw failure
                }
            }
            assertEquals(listOf(existing), root.listFiles()!!.toList())
        }
        assertEquals("original", existing.readText())
    }

    @Test fun packAndSingleFileShareOneNoClobberBoundary() {
        val pack = previewGuides(root, listOf("CAMp.txt"), { it }) { "pack".byteInputStream() }
        assertThrows(FileAlreadyExistsException::class.java) {
            publishGuide(root, "camp.txt") { temp ->
                temp.writeText("single")
                assertEquals(1, pack.confirm(root).count)
            }
        }
        assertEquals("pack", root.listFiles()!!.single().readText())
        assertEquals("Already in Library", pack.confirm(root).rows.single().status)
    }

    @Test fun racingWritersNeverPartiallyReplaceOneAnother() {
        val ready = CyclicBarrier(2)
        val results = arrayOfNulls<Throwable>(2)
        val names = listOf("North.md", "NORTH.MD")
        names.mapIndexed { i, name -> thread {
            results[i] = runCatching { publishGuide(root, name) { tmp ->
                tmp.writeText(name)
                ready.await(10, TimeUnit.SECONDS)
            } }.exceptionOrNull()
        } }.forEach { it.join() }
        assertEquals(1, results.count { it == null })
        assertEquals(1, results.count { it is FileAlreadyExistsException })
        assertEquals(names[results.indexOf(null)], root.listFiles()!!.single().readText())
    }
}
