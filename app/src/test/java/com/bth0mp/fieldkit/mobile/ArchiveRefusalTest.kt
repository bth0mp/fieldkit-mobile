package com.bth0mp.fieldkit.mobile

import com.github.luben.zstd.Zstd
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveRefusalTest {
    @get:Rule val folder = TemporaryFolder()
    private val old = "This archive uses an older ZIM format (version 5). Get a current edition."
    private val xz = "This archive uses XZ compression, which Fieldkit cannot read. Get a current edition."

    private class Cluster(val kind: Int, val body: ByteArray)
    private class Item(val title: String, val cluster: Int, val blob: Int)

    // Uncompressed body: a table of blob starts, then the blobs.
    private fun blobs(vararg parts: ByteArray): ByteArray {
        val table = (parts.size + 1) * 4
        val body = ByteBuffer.allocate(table + parts.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        var start = table
        for (part in parts) { body.putInt(start); start += part.size }
        body.putInt(start)
        for (part in parts) body.put(part)
        return body.array()
    }

    // A minimal ZIM: one plain-text entry per item, in title order, and the given clusters in order.
    private fun zim(file: File, major: Int = 6, clusters: List<Cluster>, items: List<Item>): File {
        val mime = "text/plain\u0000\u0000".toByteArray()
        val offsetsAt = 80
        val mimeAt = offsetsAt + clusters.size * 8
        val pathsAt = mimeAt + mime.size
        val entriesAt = pathsAt + items.size * 8
        var at = entriesAt + items.size * 48
        val pointers = clusters.map { cluster -> at.toLong().also { at += 1 + cluster.body.size } }
        val buffer = ByteBuffer.allocate(at + 16).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(0, 72173914).putShort(4, major.toShort()).putInt(24, items.size).putInt(28, clusters.size)
        buffer.putLong(32, pathsAt.toLong()).putLong(48, offsetsAt.toLong()).putLong(56, mimeAt.toLong())
        pointers.forEachIndexed { i, pointer -> buffer.putLong(offsetsAt + i * 8, pointer) }
        buffer.position(mimeAt)
        buffer.put(mime)
        items.forEachIndexed { i, item ->
            val entry = entriesAt + i * 48
            buffer.putLong(pathsAt + i * 8, entry.toLong())
            buffer.put(entry + 3, 'C'.code.toByte()).putInt(entry + 8, item.cluster).putInt(entry + 12, item.blob)
            buffer.position(entry + 16)
            buffer.put("P%06d\u0000${item.title}\u0000".format(i).toByteArray())
        }
        clusters.forEachIndexed { i, cluster ->
            buffer.position(pointers[i].toInt())
            buffer.put(cluster.kind.toByte())
            buffer.put(cluster.body)
        }
        file.writeBytes(buffer.array())
        return file
    }

    @Test fun versionFiveIsRefusedWithItsReason() {
        val file = zim(folder.newFile("old.zim"), major = 5, clusters = listOf(Cluster(1, blobs("Boil water".toByteArray()))),
            items = listOf(Item("Water", 0, 0)))
        assertEquals(old, assertThrows(ArchiveRefusal::class.java) { Archive(file) }.reason)
    }

    @Test fun xzFirstBlockIsRefusedBeforeAnyArticleIsRead() {
        val file = zim(folder.newFile("xz.zim"), clusters = listOf(Cluster(4, blobs("Boil water".toByteArray()))),
            items = listOf(Item("Water", 0, 0)))
        assertEquals(xz, assertThrows(ArchiveRefusal::class.java) { Archive(file) }.reason)
    }

    @Test fun indexBuildStopsAtTheFirstUnreadableBlock() {
        val items = (0 until 10).map { Item("Item %02d".format(it), if (it < 3) 0 else 1, 0) }
        val file = zim(folder.newFile("late-xz.zim"), clusters = listOf(
            Cluster(1, blobs("Alpha".toByteArray())), Cluster(4, blobs("Beta".toByteArray()))), items = items)
        val archive = Archive(file)
        var stored = 0
        var checkpoints = 0
        val refusal = assertThrows(ArchiveRefusal::class.java) {
            archive.visitBodies({}, checkpoint = { checkpoints++ }) { _, _ -> stored++ }
        }
        assertEquals(xz, refusal.reason)
        assertEquals(3, stored)
        assertEquals(3, checkpoints)
    }

    @Test fun articleOfExactlyOneMegabyteStillReads() {
        val file = zim(folder.newFile("edge.zim"), clusters = listOf(Cluster(1, blobs(ByteArray(1_048_576) { 97 }))),
            items = listOf(Item("Edge", 0, 0)))
        val archive = Archive(file)
        assertEquals(1_048_576, archive.read(archive.lookup("Edge").single()).length)
    }

    @Test fun articleLargerThanOneMegabyteHasItsOwnMessage() {
        val file = zim(folder.newFile("long.zim"), clusters = listOf(Cluster(1, blobs(ByteArray(1_048_577) { 97 }))),
            items = listOf(Item("Long", 0, 0)))
        val archive = Archive(file)
        val refusal = assertThrows(ArchiveRefusal::class.java) { archive.read(archive.lookup("Long").single()) }
        assertEquals("This article is over 1 MB, the most Fieldkit can show.", refusal.reason)
    }

    @Test fun uncompressedSectionLargerThanEightMegabytesHasItsOwnMessage() {
        val parts = List(10) { ByteArray(1_048_576) { 98 } }.toTypedArray()
        val file = zim(folder.newFile("section.zim"), clusters = listOf(Cluster(1, blobs(*parts))),
            items = listOf(Item("First", 0, 0), Item("Last", 0, 9)))
        val archive = Archive(file)
        assertEquals(1_048_576, archive.read(archive.lookup("First").single()).length)
        val refusal = assertThrows(ArchiveRefusal::class.java) { archive.read(archive.lookup("Last").single()) }
        assertEquals("A section of this archive is over 8 MB, the most Fieldkit can read.", refusal.reason)
    }

    @Test fun compressedSectionLargerThanEightMegabytesHasItsOwnMessage() {
        val frame = Zstd.compress(blobs(ByteArray(9 * 1_048_576) { 99 }))
        val file = zim(folder.newFile("zstd-section.zim"), clusters = listOf(Cluster(5, frame)),
            items = listOf(Item("Huge", 0, 0)))
        val archive = Archive(file)
        val refusal = assertThrows(ArchiveRefusal::class.java) { archive.read(archive.lookup("Huge").single()) }
        assertEquals("A section of this archive is over 8 MB, the most Fieldkit can read.", refusal.reason)
    }
}
