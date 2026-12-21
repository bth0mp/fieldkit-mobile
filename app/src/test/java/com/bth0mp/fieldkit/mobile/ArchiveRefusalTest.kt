package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.ZimTestFiles.Cluster
import com.bth0mp.fieldkit.mobile.ZimTestFiles.Item
import com.bth0mp.fieldkit.mobile.ZimTestFiles.blobs
import com.github.luben.zstd.Zstd
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveRefusalTest {
    @get:Rule val folder = TemporaryFolder()
    private val old = "This archive uses an older ZIM format (version 5). Get a current edition."
    private val xz = "This archive uses XZ compression, which Fieldkit cannot read. Get a current edition."

    private fun zim(file: File, major: Int = 6, clusters: List<Cluster>, items: List<Item>) =
        ZimTestFiles.write(file, major, clusters, items)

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
