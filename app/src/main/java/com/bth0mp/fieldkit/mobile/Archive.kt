package com.bth0mp.fieldkit.mobile

import com.github.luben.zstd.Zstd
import org.jsoup.Jsoup
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

// Read only ordinary text entries. Never execute a page, follow links or load external media.
class Archive(private val file: File) {
    data class Article(val name: String, val cluster: Int, val blob: Int, val html: Boolean)
    private val header = RandomAccessFile(file, "r").use { it.block(0, 80) }
    private val entries = header.getInt(24)
    private val clusters = header.getInt(28)
    private val paths = header.getLong(32)
    private val offsets = header.getLong(48)
    val partial get() = entries > 30000

    init {
        require(header.getInt(0) == 72173914 && header.getShort(4).toInt() == 6)
        require(entries > 0 && clusters > 0 && paths in 80..file.length() - entries * 8L)
        require(offsets in 80..file.length() - clusters * 8L)
    }

    private fun RandomAccessFile.block(start: Long, length: Int): ByteBuffer {
        require(start >= 0 && start <= length() - length)
        seek(start)
        return ByteBuffer.wrap(ByteArray(length).also { readFully(it) }).order(LITTLE_ENDIAN)
    }

    private val index by lazy {
        RandomAccessFile(file, "r").use { f ->
            val mime = header.getLong(56)
            require(mime in 80 until f.length())
            val formats = f.block(mime, minOf(8192L, f.length()-mime).toInt()).array()
                .decodeToString().substringBefore("\u0000\u0000").split('\u0000')
            val pointers = f.block(paths, minOf(entries, 30000) * 8)
            buildList {
                while (pointers.hasRemaining()) {
                    val pos = pointers.long
                    require(pos in 80..f.length()-16)
                    val row = f.block(pos, minOf(1024L, f.length()-pos).toInt())
                    val type = formats.getOrNull(row.getShort(0).toInt()) ?: continue
                    if (row[3].toInt().toChar() !in "AC" || type !in listOf("text/html", "text/plain")) continue
                    val data = row.array()
                    var end = 16
                    while (end < data.size && data[end].toInt() != 0) end++
                    val start = end + 1
                    var last = start
                    while (last < data.size && data[last].toInt() != 0) last++
                    if (last >= data.size) continue
                    val title = data.decodeToString(start, last).ifBlank { data.decodeToString(16, end).replace('_', ' ') }
                    if (title.isNotBlank()) add(Article(title, row.getInt(8), row.getInt(12), type == "text/html"))
                }
            }
        }
    }

    fun lookup(query: String) = index.asSequence().filter { it.name.contains(query.trim(), true) }.take(80).toList()

    fun read(item: Article): String = RandomAccessFile(file, "r").use { f ->
        require(item.cluster in 0 until clusters && item.blob >= 0)
        val ptr = f.block(offsets + 8L * item.cluster, 8).long
        require(ptr in 80 until f.length())
        val kind = f.block(ptr, 1)[0].toInt()
        val max = 8 * 1024 * 1024
        val block = when (kind) {
            0, 1 -> f.block(ptr+1, minOf(max.toLong(), f.length()-ptr-1).toInt())
            5 -> {
                // Index tables can precede or follow the final cluster. Decode just its frame.
                val next = if (item.cluster + 1 < clusters) f.block(offsets + 8L * (item.cluster + 1), 8).long
                    else header.getLong(72).takeIf { it != 0L } ?: f.length()
                require(next in ptr + 2..f.length())
                val bytes = f.block(ptr + 1, minOf(max.toLong(), next - ptr - 1).toInt()).array()
                val frame = Zstd.findFrameCompressedSize(bytes)
                require(frame in 1..bytes.size.toLong())
                val dest = ByteArray(max)
                val size = Zstd.decompressByteArray(dest, 0, max, bytes, 0, frame.toInt())
                require(size in 4..max.toLong())
                ByteBuffer.wrap(dest, 0, size.toInt()).order(LITTLE_ENDIAN)
            }
            else -> error("Unsupported compression")
        }
        val table = block.getInt(0)
        require(table in 8..block.limit() && item.blob < table / 4 - 1)
        val start = block.getInt(item.blob * 4)
        val end = block.getInt(item.blob * 4 + 4)
        require(start in table..end && end <= block.limit() && end - start <= 1024 * 1024)
        val raw = block.array().decodeToString(start, end)
        if (!item.html) raw else Jsoup.parse(raw).apply {
            select("script, style, nav, footer, .mw-editsection, .noprint").remove()
        }.body().wholeText().lineSequence().map { it.trim() }.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }
}