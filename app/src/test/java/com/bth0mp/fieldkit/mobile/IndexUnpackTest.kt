package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.ZimTestFiles.Cluster
import com.bth0mp.fieldkit.mobile.ZimTestFiles.Item
import com.bth0mp.fieldkit.mobile.ZimTestFiles.blobs
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IndexUnpackTest {
    @get:Rule val folder = TemporaryFolder()

    private fun small(text: String) = Cluster(1, blobs(text.toByteArray()))

    // Counts cluster unpacks for one indexing pass over every entry.
    private fun indexPass(file: File): Int {
        val archive = Archive(file)
        archive.visitBodies({}) { _, _ -> }
        return archive.clusterReads
    }

    @Test fun interleavedSmallClustersAreUnpackedOncePerCluster() {
        val file = ZimTestFiles.write(folder.newFile("two.zim"), clusters = listOf(small("Text 0"), small("Text 1")),
            items = (0 until 10).map { Item("Item %02d".format(it), it % 2, 0) })
        assertEquals(2, indexPass(file))
    }

    @Test fun threeInterleavedSmallClustersAreUnpackedOncePerCluster() {
        val file = ZimTestFiles.write(folder.newFile("three.zim"),
            clusters = listOf(small("Text 0"), small("Text 1"), small("Text 2")),
            items = (0 until 9).map { Item("Item %02d".format(it), it % 3, 0) })
        assertEquals(3, indexPass(file))
    }

    @Test fun decodedBlocksHeldAreBoundedByBytes() {
        // Each section is about 8 MB, so two fit in the byte limit and a third forces a new unpack on each switch.
        val large = { Cluster(1, blobs(*Array(8) { ByteArray(1_048_576) { 65 } })) }
        val file = ZimTestFiles.write(folder.newFile("large.zim"), clusters = listOf(large(), large(), large()),
            items = (0 until 6).map { Item("Item %02d".format(it), it % 3, 0) })
        assertEquals(6, indexPass(file))
    }

    @Test fun fixtureIndexPassUnpacksEachClusterOnce() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val clusters = mutableListOf<Int>()
        archive.visitBodies({}) { item, _ -> clusters.add(item.cluster) }
        assertEquals(clusters.distinct().size, archive.clusterReads)
    }
}
