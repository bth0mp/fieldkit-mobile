package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Small synthetic ZIM files for reader tests: plain-text entries only, one per item, in the order given.
internal object ZimTestFiles {
    class Cluster(val kind: Int, val body: ByteArray)
    class Item(val title: String, val cluster: Int, val blob: Int)

    // An uncompressed cluster body: a table of blob starts, then the blobs.
    fun blobs(vararg parts: ByteArray): ByteArray {
        val table = (parts.size + 1) * 4
        val body = ByteBuffer.allocate(table + parts.sumOf { it.size }).order(ByteOrder.LITTLE_ENDIAN)
        var start = table
        for (part in parts) { body.putInt(start); start += part.size }
        body.putInt(start)
        for (part in parts) body.put(part)
        return body.array()
    }

    fun write(file: File, major: Int = 6, clusters: List<Cluster>, items: List<Item>): File {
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
}
