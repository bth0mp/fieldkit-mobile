package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ArchiveLinksTest {
    private fun sample(): Archive {
        val path = System.getenv("ZIM_SAMPLE")
        org.junit.Assume.assumeTrue(path != null)
        return Archive(File(path!!))
    }

    @Test fun aliasKeepsCanonicalDirectoryPathForRelativeLinks() {
        val archive = sample()
        val item = archive.lookup("Cilantro").single()
        assertTrue(item.key.contains("Coriander"))
        assertEquals(archive.lookup("Coriander").single().key, item.key)
        assertEquals(item.copy(key = ""), archive.scanTitles("Cilantro", 2, {}, aliases = true, keepKeys = false).single())
    }

    @Test fun realArticleOpensLocalDestinationAndReturnsWithoutChangingEvidence() {
        val archive = sample()
        val source = ShelfSource("field.zim", archive = { archive })
        val item = archive.lookup("Cilantro").single()
        val root = archive.reader(source, item, archive.stamp())
        assertEquals(archive.read(item), root.document.body)
        assertTrue("No destinations on ${item.key}", root.targets.isNotEmpty())
        val link = root.targets.first()
        root.filter = "herb"
        root.row = 2
        root.offset = 35
        val next = archive.follow(source, root, link) {}
        assertEquals("C/Cooking", next.item.key)
        assertEquals("", next.filter)
        assertEquals(0, next.row)
        assertEquals(0, next.offset)
        assertNotEquals(root.document.title, next.document.title)
        val target = archive.lookup(next.document.title.substringBefore(" · ")).first { it.key == next.item.key }
        assertEquals(source.document("${target.name} · field.zim", archive.read(target), archive, target), next.document)
        val previous = next.previous!!
        assertSame(root, previous)
        assertEquals("herb", previous.filter)
        assertEquals(2, previous.row)
        assertEquals(35, previous.offset)
        assertNull(previous.previous)
    }

    @Test fun onlyRelativeSameNamespaceArticlePaths() {
        val base = "C/sub/Story"
        assertEquals("C/sub/Child", localTarget(base, "./Child#part"))
        assertEquals("C/Café+tea", localTarget(base, "../Caf%C3%A9+tea"))
        assertEquals("A/Next", localTarget("A/Last", "../A/Next"))
        for (bad in listOf("#top", "Story#part", "//web", "/absolute", "https://site", "file:/x",
            "javascript:bad()", "data%3Ahi", "content://x", "?query", "a\\b", "a%2Fb", "%5c",
            "../../M/Title", "../../../C/X", "../../A/Title", "%2E%2E/Title", "bad%", "%C0%AF",
            "a%00b", "a%0Ab", "a%252Fb", "x\u202ey", "a//b", "a/..", "a/", "x".repeat(513))) {
            assertNull(bad, localTarget(base, bad))
        }
    }

    @Test fun multibyteDirectoryKeyCanExtendBeyondOneKilobyte() {
        val file = File.createTempFile("paths", ".zim")
        try {
            val path = "水".repeat(510)
            val key = requireNotNull(localTarget("C/Start", path))
            val data = java.nio.ByteBuffer.allocate(1800).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            data.putInt(0, 72173914).putShort(4, 6).putInt(24, 1).putInt(28, 1)
            data.putLong(32, 80).putLong(48, 88).putLong(56, 96).putLong(80, 128)
            data.position(96)
            data.put("text/plain\u0000\u0000".toByteArray())
            data.put(131, 'C'.code.toByte()).position(144)
            data.put("$path\u0000Water\u0000".toByteArray())
            file.writeBytes(data.array())
            val archive = Archive(file)
            assertEquals("Water", archive.exact(key) {}?.name)
            assertNull(archive.exact(key.dropLast(1)) {})
        } finally { file.delete() }
    }

    @Test fun boundedLinksWithoutNetworkOrBaseOverrides() {
        val file = File.createTempFile("links", ".zim")
        try {
            fun read(html: String): ArticlePage {
                val bytes = html.toByteArray()
                val data = java.nio.ByteBuffer.allocate(137 + bytes.size).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                data.putInt(0, 72173914).putShort(4, 6).putInt(24, 1).putInt(28, 1)
                data.putLong(32, 80).putLong(48, 88).putLong(88, 128).position(128)
                data.put(1).putInt(8).putInt(8 + bytes.size).put(bytes)
                file.writeBytes(data.array())
                val archive = Archive(file)
                return archive.reader(ShelfSource("test.zim"), Archive.Article("Start", 0, 0, true, key = "C/Start"), archive.stamp())
            }
            val html = "<nav><a href='Skip'>skip</a></nav><a href='//site'>outside</a>" +
                (1..50).joinToString("") { "<a href='Page$it'>read</a>" }
            assertEquals((1..40).map { "C/Page$it" }, read(html).targets.toList())
            assertTrue(read("<base href='https://site/'>$html").targets.isEmpty())
            assertEquals(setOf("C/One"), read("<a href='One'>link</a>".repeat(256) + html).targets)
        } finally { file.delete() }
    }

    @Test fun cancelledMissingStaleAndDepthLimitedReadsPreserveOriginal() {
        val archive = sample()
        val source = ShelfSource("field.zim", archive = { archive })
        val item = archive.lookup("Coriander").single()
        val root = archive.reader(source, item, archive.stamp())
        val link = root.targets.first()
        val original = root.document
        var checks = 0
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            archive.follow(source, root, link) { if (++checks == 2) throw java.util.concurrent.CancellationException() }
        }
        assertThrows(IllegalArgumentException::class.java) { archive.reader(source, item, "changed") }
        assertThrows(IllegalArgumentException::class.java) { archive.follow(source, root, "C/not-on-page") {} }
        assertNull(archive.exact(item.key + "_missing") {})
        assertNull(archive.exact(item.key.dropLast(1)) {})
        val alias = archive.exact(item.key.replace("Coriander", "Cilantro")) {}
        assertEquals(item, alias?.copy(alias = null))
        var page = root
        repeat(3) { page = ArticlePage(item, original, root.targets, page) }
        assertThrows(IllegalArgumentException::class.java) { archive.follow(source, page, link) {} }
        assertSame(original, root.document)
        assertSame(root, archive.follow(source, root, link) {}.previous)
    }
}
