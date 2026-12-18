package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.util.concurrent.CancellationException

class ArchiveAliasTest {
    @Test fun realAlternateNameOpensAndCitesTheSameArticle() {
        val sample = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeTrue(sample != null)
        val archive = Archive(File(sample!!))
        val shelf = listOf(ShelfSource("guide.zim", archive = { archive }))
        val original = searchShelf(shelf, "Coriander").hits.single().read()
        val hit = searchShelf(shelf, "cilantro").hits.single()
        assertEquals("Cilantro → Coriander", hit.label)
        val passage = hit.read()
        assertTrue(passage.body.isNotBlank())
        assertEquals(original.title, passage.title)
        assertEquals(original.body, passage.body)
        assertEquals(original.links, passage.links)
    }

    private fun directory(targets: List<Int>, hidden: Int = -1, test: (Archive) -> Unit) {
        val file = File.createTempFile("aliases", ".zim")
        try {
            val count = targets.size + 1
            val b = ByteBuffer.allocate(160 + count * 64).order(LITTLE_ENDIAN)
            b.putInt(0, 72173914).putShort(4, 6).putInt(24, count).putInt(28, 1)
            b.putLong(32, 160).putLong(48, 80).putLong(56, 88).putLong(80, 128)
            b.position(88)
            b.put("text/plain\u0000\u0000".toByteArray())
            b.position(128)
            b.put(1).putInt(8).putInt(12).put("body".toByteArray())
            repeat(count) { i ->
                val offset = 160 + count * 8 + i * 56
                b.putLong(160 + i * 8, offset.toLong())
                b.put(offset + 3, (if (i == hidden) 'M' else 'C').code.toByte())
                if (i == targets.size) {
                    b.position(offset + 16)
                    b.put("main\u0000River\u0000".toByteArray())
                } else {
                    b.putShort(offset, -1).putInt(offset + 8, targets[i])
                    b.position(offset + 12)
                    b.put("Side_path_$i\u0000\u0000".toByteArray())
                }
            }
            file.writeBytes(b.array())
            val before = file.readBytes()
            test(Archive(file))
            assertArrayEquals(before, file.readBytes())
        } finally { file.delete() }
    }

    @Test fun chainResolvesOnceWithoutDuplicatingTheBodyIndex() = directory(listOf(1, 2)) { archive ->
        val item = archive.lookup("side path").single()
        assertEquals("River", item.name)
        assertEquals("body", archive.read(item))
        assertEquals(1, archive.lookup("").size)
        assertEquals("River", archive.lookup("i").single().name) // matches aliases and direct title
        val indexed = mutableListOf<String>()
        archive.visitBodies({}) { article, _ -> indexed.add(article.name) }
        assertEquals(listOf("River"), indexed)
    }

    @Test fun badTargetsCyclesAndMetadataCannotHideLaterValidEntries() {
        directory(listOf(1, 0, -1, 500, 5)) { archive ->
            assertEquals("River", archive.lookup("side").single().name)
        }
        for (hidden in 0..2) directory(listOf(1, 2), hidden) { archive ->
            assertTrue(archive.lookup("side path 0").isEmpty())
        }
    }

    @Test fun boundedChainAndCooperativeCancellation() = directory((1..9).toList()) { archive ->
        assertTrue(archive.lookup("side path 0").isEmpty())
        assertEquals("River", archive.lookup("side path 1").single().name)
        var calls = 0
        assertThrows(CancellationException::class.java) {
            archive.titlePage("side path 1") { if (++calls == 6) throw CancellationException() }
        }
        assertEquals("River", archive.lookup("side path 1").single().name)
    }

    @Test fun budgetContinuesOnNextPageAndSignalsPartialShelfSearch() = directory(List(128) { it } + 129) { archive ->
        val page = archive.titlePage("side") {}
        assertTrue(page.hits.isEmpty() && page.more)
        assertEquals(128, page.through)
        assertEquals("River", archive.titlePage("side", page.through, page.edition) {}.hits.single().name)
        assertTrue(searchShelf(listOf(ShelfSource("sample", archive = { archive })), "side").limited)
    }
}
