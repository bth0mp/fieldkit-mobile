package com.bth0mp.fieldkit.mobile

import com.github.luben.zstd.Zstd
import org.jsoup.Jsoup
import java.io.File
import java.io.FileInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

// Read only ordinary text entries. Never execute a page, follow links or load external media.
class Archive(private val open: () -> FileInputStream) {
    constructor(file: File) : this({ file.inputStream() })
    data class Article(val name: String, val cluster: Int, val blob: Int, val html: Boolean)
    private val header = open().use { it.block(0, 80) }
    private val entries = header.getInt(24)
    private val clusters = header.getInt(28)
    private val paths = header.getLong(32)
    private val offsets = header.getLong(48)
    internal data class TitlePage(val first: Int, val through: Int, val total: Int, val edition: String,
                                  val hits: List<Article>) {
        val more get() = through < total
    }

    init {
        require(header.getInt(0) == 72173914 && header.getShort(4).toInt() == 6)
        val size = open().use { it.channel.size() }
        require(entries > 0 && clusters > 0 && paths in 80..size - entries * 8L)
        require(offsets in 80..size - clusters * 8L)
    }

    private fun FileInputStream.block(start: Long, length: Int): ByteBuffer {
        require(start >= 0 && length >= 0 && start <= channel.size() - length)
        channel.position(start)
        return ByteBuffer.wrap(ByteArray(length).also { DataInputStream(this).readFully(it) }).order(LITTLE_ENDIAN)
    }

    internal fun titlePage(query: String, first: Int = 0, expected: String? = null,
                           checkActive: () -> Unit): TitlePage {
        require(first in 0 until entries && query.length <= 950)
        checkActive()
        val edition = stamp()
        require(expected == null || expected == edition)
        val end = first + minOf(entries - first, 50000)
        var through = first
        val hits = scanTitles(query.trim(), 80, checkActive, end, first, scanned = { through = it })
        checkActive()
        require(stamp() == edition)
        return TitlePage(first, through, entries, edition, hits)
    }

    internal fun sampleTitle(query: String, checkActive: () -> Unit) =
        scanTitles(query, 1, checkActive, minOf(entries, 30000)).firstOrNull()

    // Keep only a pointer page and a directory window, even for multi-GB files.
    internal fun scanTitles(query: String, limit: Int, checkActive: () -> Unit, end: Int = entries,
                            first: Int = 0, scanned: (Int) -> Unit = {}, visit: ((Article, Int) -> Unit)? = null): List<Article> {
        return open().use { f ->
            require(f.block(0, 80) == header)
            val length = f.channel.size()
            val mime = header.getLong(56)
            require(mime in 80 until length)
            val formats = f.block(mime, minOf(8192L, length - mime).toInt()).array()
                .decodeToString().substringBefore("\u0000\u0000").split('\u0000')
            var base = -1L
            var page = ByteBuffer.allocate(0)
            buildList {
                require(first in 0..end && end <= entries)
                var i = first
                while (i < end && size < limit) {
                    checkActive()
                    val pointers = f.block(paths + i * 8L, minOf(end - i, 4096) * 8)
                    while (pointers.hasRemaining() && size < limit) {
                        if (i++ % 64 == 0) checkActive()
                        val pos = pointers.long
                        require(pos in 80..length - 16)
                        val count = minOf(1024L, length - pos).toInt()
                        if (pos < base || pos + count > base + page.capacity()) {
                            base = pos
                            page = f.block(pos, minOf(65536L, length - pos).toInt())
                        }
                        val offset = (pos - base).toInt()
                        val type = formats.getOrNull(page.getShort(offset).toInt()) ?: continue
                        if (page[offset + 3].toInt().toChar() !in "AC" || (type != "text/html" && type != "text/plain")) continue
                        val data = page.array()
                        val stop = offset + count
                        var pathEnd = offset + 16
                        while (pathEnd < stop && data[pathEnd].toInt() != 0) pathEnd++
                        val start = pathEnd + 1
                        var last = start
                        while (last < stop && data[last].toInt() != 0) last++
                        if (last >= stop) continue
                        val title = data.decodeToString(start, last).ifBlank { data.decodeToString(offset + 16, pathEnd).replace('_', ' ') }
                        if (title.isNotBlank() && title.contains(query, true)) {
                            val item = Article(title, page.getInt(offset + 8), page.getInt(offset + 12), type == "text/html")
                            if (visit == null) add(item) else visit(item, i)
                        }
                    }
                }
                scanned(i)
            }
        }
    }

    fun lookup(query: String) = titlePage(query) {}.hits

    internal data class Coverage(val count: Int, val skipped: Int, val nextEntry: Int = 0)

    internal fun validate(cursor: Coverage) {
        require(cursor.nextEntry in 0..entries && cursor.count in 0..cursor.nextEntry &&
            cursor.skipped in 0..cursor.nextEntry - cursor.count)
    }

    // Bind derived data to this edition (v6 header including UUID, length and stored checksum).
    internal fun stamp(): String = open().use { f ->
        require(f.block(0, 80) == header)
        val size = f.channel.size()
        val checksum = header.getLong(72)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(header.array())
        digest.update(size.toString().toByteArray())
        if (checksum > 0) digest.update(f.block(checksum, 16).array())
        java.math.BigInteger(1, digest.digest()).toString(16)
    }

    // Keep one cluster, not one stream or decompression buffer per article.
    internal fun visitBodies(checkActive: () -> Unit, resume: Coverage = Coverage(0, 0),
                             checkpoint: (Coverage) -> Unit = {},
                             store: (Article, String) -> Unit): Coverage = open().use { f ->
        require(f.block(0, 80) == header)
        validate(resume)
        var current = -1
        var block: ByteBuffer? = null
        var count = resume.count
        var skipped = resume.skipped
        scanTitles("", Int.MAX_VALUE, checkActive, first = resume.nextEntry) { item, next ->
            checkActive()
            val body = try {
                if (item.cluster != current) {
                    block = cluster(f, item.cluster)
                    current = item.cluster
                }
                decode(item, requireNotNull(block))
            } catch (e: java.util.concurrent.CancellationException) { throw e }
            catch (e: java.io.IOException) { throw e }
            catch (_: RuntimeException) { null }
            if (body.isNullOrBlank()) skipped++ else {
                store(item, body)
                count++
            }
            checkpoint(Coverage(count, skipped, next))
        }
        Coverage(count, skipped, entries)
    }

    fun read(item: Article): String = open().use { f ->
        require(f.block(0, 80) == header)
        decode(item, cluster(f, item.cluster))
    }

    private fun cluster(f: FileInputStream, cluster: Int): ByteBuffer {
        require(cluster in 0 until clusters)
        val ptr = f.block(offsets + 8L * cluster, 8).long
        require(ptr in 80 until f.channel.size())
        val kind = f.block(ptr, 1)[0].toInt()
        val max = 8 * 1024 * 1024
        return when (kind) {
            0, 1 -> f.block(ptr+1, minOf(max.toLong(), f.channel.size()-ptr-1).toInt())
            5 -> {
                // Index tables can precede or follow the final cluster. Decode just its frame.
                val next = if (cluster + 1 < clusters) f.block(offsets + 8L * (cluster + 1), 8).long
                    else header.getLong(72).takeIf { it != 0L } ?: f.channel.size()
                require(next in ptr + 2..f.channel.size())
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
    }

    private fun decode(item: Article, block: ByteBuffer): String {
        require(item.blob >= 0)
        val table = block.getInt(0)
        require(table in 8..block.limit() && item.blob < table / 4 - 1)
        val start = block.getInt(item.blob * 4)
        val end = block.getInt(item.blob * 4 + 4)
        require(start in table..end && end <= block.limit() && end - start <= 1024 * 1024)
        val raw = block.array().decodeToString(start, end)
        return if (!item.html) raw else Jsoup.parse(raw).apply {
            select("script, style, nav, footer, .mw-editsection, .noprint").remove()
        }.body().wholeText().lineSequence().map { it.trim() }.joinToString("\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }
}