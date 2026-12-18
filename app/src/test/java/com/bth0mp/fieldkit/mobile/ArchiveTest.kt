package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File

class ArchiveTest {
    @Test fun finalCompressedClusterAfterIndex() {
        val file = File.createTempFile("last-cluster", ".zim")
        try {
            val blob = byteArrayOf(8, 0, 0, 0, 10, 0, 0, 0, 79, 75)
            val frame = com.github.luben.zstd.Zstd.compress(blob)
            val buffer = java.nio.ByteBuffer.allocate(128 + 1 + frame.size + 16).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(0, 72173914).putShort(4, 6).putInt(24, 1).putInt(28, 1)
            buffer.putLong(32, 80).putLong(48, 88).putLong(72, buffer.capacity() - 16L)
            buffer.putLong(88, 128).position(128)
            buffer.put(5).put(frame)
            file.writeBytes(buffer.array())
            assertEquals("OK", Archive(file).read(Archive.Article("Test", 0, 0, false)))
        } finally { file.delete() }
    }

    @Test fun realArchiveOpensExactArticle() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val archive = Archive(File(sample!!))
        val item = archive.lookup("abacus").single { it.name == "Abacus" }
        assertTrue(archive.read(item).contains("abacus", ignoreCase = true))
        assertFalse(archive.read(item).lines().any { it.isNotEmpty() && it.isBlank() })
        assertTrue(archive.lookup("").isNotEmpty())
    }

    @Test fun linkedFileReopensAndReleasesEachStream() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeTrue(sample != null)
        val streams = mutableListOf<java.io.FileInputStream>()
        var revoked = false
        val archive = Archive {
            if (revoked) throw SecurityException()
            File(sample!!).inputStream().also { streams.add(it) }
        }
        val article = archive.lookup("Abacus").first { it.name == "Abacus" }
        assertTrue(archive.read(article).contains("abacus", true))
        assertTrue(streams.size >= 3 && streams.none { it.channel.isOpen })
        revoked = true
        assertThrows(SecurityException::class.java) { archive.read(article) }
    }
}
