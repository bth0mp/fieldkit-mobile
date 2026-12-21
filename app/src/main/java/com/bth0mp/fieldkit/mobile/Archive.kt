package com.bth0mp.fieldkit.mobile

import com.github.luben.zstd.Zstd
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor
import java.io.File
import java.io.FileInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN

// A file, article or section the reader cannot use. A partial refusal skips only that article or section while indexing.
internal class ArchiveRefusal(val reason: String, val partial: Boolean = false) : IllegalArgumentException(reason)

private const val XZ_REASON = "This archive uses XZ compression, which Fieldkit cannot read. Get a current edition."
private const val ARTICLE_LIMIT = "This article is over 1 MB, the most Fieldkit can show."
private const val BLOCK_LIMIT = "A section of this archive is over 8 MB, the most Fieldkit can read."
private const val MAX_SECTION = 8 * 1024 * 1024
private const val BLOCK_BYTES = 16L * 1024 * 1024
private const val TITLE_PAGE_NANOS = 2_000_000_000L

// Decoded clusters for one indexing pass. A cluster is loaded only after room is made for the largest section,
// so the bytes held never pass the limit, not even briefly.
private class BlockCache(private val limit: Long, private val load: (Int) -> ByteBuffer) {
    private val blocks = LinkedHashMap<Int, ByteBuffer>(8, 0.75f, true)
    private var held = 0L

    operator fun get(cluster: Int): ByteBuffer {
        blocks[cluster]?.let { return it }
        val oldest = blocks.entries.iterator()
        while (held + MAX_SECTION > limit && oldest.hasNext()) {
            held -= oldest.next().value.array().size
            oldest.remove()
        }
        return load(cluster).also {
            blocks[cluster] = it
            held += it.array().size
        }
    }
}

// Read only ordinary text entries. Never execute a page or open an external resource.
class Archive(private val open: () -> FileInputStream) {
    constructor(file: File) : this({ file.inputStream() })
    data class Article(val name: String, val cluster: Int, val blob: Int, val html: Boolean,
                       val alias: String? = null, val key: String = "") {
        val label get() = alias?.let { "$it → $name" } ?: name
    }

    private data class Entry(val title: String, val article: Article?, val target: Int)

    private fun directoryEntry(page: ByteBuffer, offset: Int, count: Int, formats: List<String>,
                               aliases: Boolean, query: String, keepKey: Boolean = true): Entry? {
        if (page[offset + 3].toInt().toChar() !in "AC") return null
        val code = page.getShort(offset).toInt()
        val redirect = code == -1
        val type = formats.getOrNull(code)
        if (redirect) {
            if (!aliases) return null
        } else if (type != "text/html" && type != "text/plain") return null
        val data = page.array()
        val stop = offset + count
        val path = offset + if (redirect) 12 else 16
        var pathEnd = path
        while (pathEnd < stop && data[pathEnd].toInt() != 0) pathEnd++
        val start = pathEnd + 1
        var last = start
        while (last < stop && data[last].toInt() != 0) last++
        if (last >= stop) return null
        val title = data.decodeToString(start, last).ifBlank { data.decodeToString(path, pathEnd).replace('_', ' ') }
        if (title.isBlank() || !title.contains(query, true)) return null
        val number = page.getInt(offset + 8)
        if (redirect) return Entry(title, null, number)
        val key = if (keepKey) data[offset + 3].toInt().toChar() + "/" + data.decodeToString(path, pathEnd) else ""
        return Entry(title, Article(title, number, page.getInt(offset + 12), type == "text/html", key = key), -1)
    }

    // Redirects are local directory indices, never paths to open. Leave the sequential scan window intact.
    private fun resolve(f: FileInputStream, length: Long, formats: List<String>, index: Int, alias: Entry,
                        checkActive: () -> Unit, shown: MutableSet<Int>, window: Long = 1024L): Article? {
        val seen = mutableSetOf(index)
        var target = alias.target
        repeat(8) {
            checkActive()
            if (target !in 0 until entries || !seen.add(target)) return null
            val pos = f.block(paths + target * 8L, 8).long
            if (pos !in 80..length - 14) return null
            val count = minOf(window, length - pos).toInt()
            val entry = directoryEntry(f.block(pos, count), 0, count, formats, true, "") ?: return null
            entry.article?.let {
                if (it.cluster !in 0 until clusters || it.blob < 0 || !shown.add(target)) return null
                return it.copy(alias = alias.title)
            }
            target = entry.target
        }
        return null
    }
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
        require(header.getInt(0) == 72173914)
        val major = header.getShort(4).toInt()
        if (major in 0..5) throw ArchiveRefusal("This archive uses an older ZIM format (version $major). Get a current edition.")
        require(major == 6)
        val size = open().use { it.channel.size() }
        require(entries > 0 && clusters > 0 && paths in 80..size - entries * 8L)
        require(offsets in 80..size - clusters * 8L)
        // The first article block decides whether the archive can be read at all.
        open().use { f ->
            val first = f.block(offsets, 8).long
            if (first in 80L until size && f.block(first, 1)[0].toInt() == 4) throw ArchiveRefusal(XZ_REASON)
        }
    }

    private fun FileInputStream.block(start: Long, length: Int): ByteBuffer {
        require(start >= 0 && length >= 0 && start <= channel.size() - length)
        channel.position(start)
        return ByteBuffer.wrap(ByteArray(length).also { DataInputStream(this).readFully(it) }).order(LITTLE_ENDIAN)
    }

    // A page ends at 80 hits, the end of the list, or about two seconds of searching, whichever comes first.
    internal fun titlePage(query: String, first: Int = 0, expected: String? = null,
                           clock: () -> Long = System::nanoTime, checkActive: () -> Unit): TitlePage {
        require(first in 0 until entries && query.length <= 950)
        checkActive()
        val edition = stamp()
        require(expected == null || expected == edition)
        val started = clock()
        var through = first
        val hits = scanTitles(query.trim(), 80, checkActive, entries, first, scanned = { through = it },
            aliases = query.isNotBlank(), keepKeys = true, stop = { clock() - started >= TITLE_PAGE_NANOS })
        checkActive()
        require(stamp() == edition)
        return TitlePage(first, through, entries, edition, hits)
    }

    internal fun sampleTitle(query: String, checkActive: () -> Unit) =
        scanTitles(query, 1, checkActive, minOf(entries, 30000)).firstOrNull()

    // Keep only a pointer page and a directory window, even for multi-GB files.
    internal fun scanTitles(query: String, limit: Int, checkActive: () -> Unit, end: Int = entries,
                            first: Int = 0, scanned: (Int) -> Unit = {}, aliases: Boolean = false,
                            keepKeys: Boolean = true, aliasesLimited: (() -> Unit)? = null,
                            stop: () -> Boolean = { false }, visit: ((Article, Int) -> Unit)? = null): List<Article> {
        return open().use { f ->
            require(f.block(0, 80) == header)
            val length = f.channel.size()
            val formats = formats(f, length)
            var base = -1L
            var page = ByteBuffer.allocate(0)
            buildList {
                require(first in 0..end && end <= entries)
                var i = first
                var remaining = 128
                val shown = mutableSetOf<Int>()
                scan@ while (i < end && size < limit) {
                    checkActive()
                    val pointers = f.block(paths + i * 8L, minOf(end - i, 4096) * 8)
                    while (pointers.hasRemaining() && size < limit) {
                        // Paged search resumes here. Shelf search still checks later direct titles.
                        if (remaining == 0 && aliasesLimited == null) break@scan
                        // Checked before a pointer is read, so the next page starts at the first unread entry.
                        if (i % 64 == 0 && stop()) break@scan
                        if (i++ % 64 == 0) checkActive()
                        val pos = pointers.long
                        require(pos in 80..length - 14)
                        val count = minOf(1024L, length - pos).toInt()
                        if (pos < base || pos + count > base + page.capacity()) {
                            base = pos
                            page = f.block(pos, minOf(65536L, length - pos).toInt())
                        }
                        val offset = (pos - base).toInt()
                        // Index visitors and shelf searches compare against rows without path metadata.
                        val retain = keepKeys && visit == null
                        val entry = directoryEntry(page, offset, count, formats, aliases, query, retain) ?: continue
                        val item = if (entry.article != null) entry.article else {
                            if (remaining == 0) {
                                aliasesLimited?.invoke()
                                continue
                            }
                            remaining--
                            val dest = resolve(f, length, formats, i - 1, entry, checkActive, shown) ?: continue
                            if (retain) dest else dest.copy(key = "")
                        }
                        if (visit != null) visit(item, i)
                        else if (!aliases || item.alias != null || shown.add(i - 1)) add(item)
                    }
                }
                scanned(i)
            }
        }
    }

    internal val entryCount get() = entries

    // Test seam: how many clusters this reader has unpacked.
    internal var clusterReads = 0
        private set

    // Read direct text entries again by their place in the directory, as scanTitles reports them to a visitor.
    internal fun articlesAt(indices: List<Int>): List<Article> = if (indices.isEmpty()) emptyList() else open().use { f ->
        require(f.block(0, 80) == header)
        val length = f.channel.size()
        val formats = formats(f, length)
        indices.map { index ->
            require(index in 0 until entries)
            val pos = f.block(paths + index * 8L, 8).long
            require(pos in 80..length - 14)
            val count = minOf(1024L, length - pos).toInt()
            requireNotNull(directoryEntry(f.block(pos, count), 0, count, formats, false, "", false)?.article)
        }
    }

    private fun formats(f: FileInputStream, length: Long): List<String> {
        val mime = header.getLong(56)
        require(mime in 80 until length)
        return f.block(mime, minOf(8192L, length - mime).toInt()).array()
            .decodeToString().substringBefore("\u0000\u0000").split('\u0000')
    }

    // Binary search the namespace + unsigned UTF-8 path table. Never fall back to a title match.
    internal fun exact(key: String, checkActive: () -> Unit): Article? = open().use { f ->
        require(key.length in 3..512 && key[0] in "AC" && key[1] == '/' && '\u0000' !in key)
        require(f.block(0, 80) == header)
        val length = f.channel.size()
        val wanted = key.substring(2).toByteArray() + 0.toByte()
        var low = 0
        var high = entries
        while (low < high) {
            checkActive()
            val mid = low + (high - low) / 2
            val pos = f.block(paths + mid * 8L, 8).long
            require(pos in 80..length - 14)
            // A 512-unit key can need three UTF-8 bytes per unit, plus header and title.
            val page = f.block(pos, minOf(4096L, length - pos).toInt())
            var order = (page[3].toInt() and 255) - key[0].code
            if (order == 0) {
                val code = page.getShort(0).toInt() and 65535
                val start = if (code >= 65533) 12 else 16
                for (i in wanted.indices) {
                    if (start + i >= page.limit()) return@use null
                    order = (page[start + i].toInt() and 255) - (wanted[i].toInt() and 255)
                    if (order != 0) break
                }
            }
            when {
                order < 0 -> low = mid + 1
                order > 0 -> high = mid
                else -> {
                    val formats = formats(f, length)
                    val entry = directoryEntry(page, 0, page.limit(), formats, true, "") ?: return@use null
                    return@use entry.article ?: resolve(f, length, formats, mid, entry, checkActive, mutableSetOf(), 4096L)
                }
            }
        }
        null
    }

    fun lookup(query: String) = titlePage(query) {}.hits

    internal data class Coverage(val count: Int, val skipped: Int, val nextEntry: Int = 0)

    internal fun validate(cursor: Coverage) {
        require(cursor.nextEntry in 0..entries && cursor.count in 0..cursor.nextEntry &&
            cursor.skipped in 0..cursor.nextEntry - cursor.count)
    }

    // Bind derived data to this edition (v6 header including UUID, length and stored checksum).
    internal fun stamp(): String = open().use { stamp(it) }

    private fun stamp(f: FileInputStream): String {
        require(f.block(0, 80) == header)
        val size = f.channel.size()
        val checksum = header.getLong(72)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(header.array())
        digest.update(size.toString().toByteArray())
        if (checksum > 0) digest.update(f.block(checksum, 16).array())
        return java.math.BigInteger(1, digest.digest()).toString(16)
    }

    // Validate and read through the same descriptor, even if a provider changes its mapping.
    // Null when the file is another edition. With the digest saved in a citation, the text is returned in the
    // form that has that digest: builds before the word-boundary fix joined blocks differently, and what was
    // saved then must still open. When neither form has it, the current text is returned and reads as changed.
    internal fun readCitation(item: Article, edition: String, checkActive: () -> Unit, digest: String? = null): String? = open().use { f ->
        if (stamp(f) != edition) return@use null
        checkActive()
        val block = cluster(f, item.cluster)
        val text = decode(item, block)
        val saved = if (digest == null || !item.html || fingerprint(text) == digest) text
            else decode(item, block, earlier = true).takeIf { fingerprint(it) == digest } ?: text
        saved.takeIf { stamp(f) == edition }
    }

    internal fun readEarlier(item: Article): String = open().use { f ->
        require(f.block(0, 80) == header)
        decode(item, cluster(f, item.cluster), earlier = true)
    }

    // Directory order jumps between clusters, so a few decoded clusters are kept, within a byte limit.
    internal fun visitBodies(checkActive: () -> Unit, resume: Coverage = Coverage(0, 0),
                             checkpoint: (Coverage) -> Unit = {},
                             store: (Article, String) -> Unit): Coverage = open().use { f ->
        require(f.block(0, 80) == header)
        validate(resume)
        val blocks = BlockCache(BLOCK_BYTES) { cluster(f, it) }
        var count = resume.count
        var skipped = resume.skipped
        scanTitles("", Int.MAX_VALUE, checkActive, first = resume.nextEntry) { item, next ->
            checkActive()
            val body = try {
                decode(item, blocks[item.cluster])
            } catch (e: java.util.concurrent.CancellationException) { throw e }
            catch (e: java.io.IOException) { throw e }
            catch (e: ArchiveRefusal) { if (e.partial) null else throw e }
            catch (_: RuntimeException) { null }
            if (body.isNullOrBlank()) skipped++ else {
                store(item, body)
                count++
            }
            checkpoint(Coverage(count, skipped, next))
        }
        Coverage(count, skipped, entries)
    }

    fun read(item: Article): String = readText(item, null)

    internal fun readText(item: Article, targets: MutableSet<String>?): String = open().use { f ->
        require(f.block(0, 80) == header)
        decode(item, cluster(f, item.cluster), targets)
    }

    private fun cluster(f: FileInputStream, cluster: Int): ByteBuffer {
        require(cluster in 0 until clusters)
        clusterReads++
        val ptr = f.block(offsets + 8L * cluster, 8).long
        require(ptr in 80 until f.channel.size())
        val kind = f.block(ptr, 1)[0].toInt()
        val max = MAX_SECTION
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
                if (Zstd.getFrameContentSize(bytes, 0, frame.toInt()) > max) throw ArchiveRefusal(BLOCK_LIMIT, partial = true)
                val dest = ByteArray(max)
                val size = Zstd.decompressByteArray(dest, 0, max, bytes, 0, frame.toInt())
                require(size in 4..max.toLong())
                ByteBuffer.wrap(dest, 0, size.toInt()).order(LITTLE_ENDIAN)
            }
            4 -> throw ArchiveRefusal(XZ_REASON)
            else -> error("Unsupported compression")
        }
    }

    // The stored text of an entry, before a page is reduced to plain text.
    internal fun source(item: Article): String = open().use { f ->
        require(f.block(0, 80) == header)
        stored(item, cluster(f, item.cluster))
    }

    private fun stored(item: Article, block: ByteBuffer): String {
        require(item.blob >= 0)
        val table = block.getInt(0)
        require(table in 8..block.limit() && item.blob < table / 4 - 1)
        val start = block.getInt(item.blob * 4)
        val end = block.getInt(item.blob * 4 + 4)
        require(start in table..end)
        if (end - start > 1024 * 1024) throw ArchiveRefusal(ARTICLE_LIMIT, partial = true)
        // Only an article in a section cut short at the read limit can end past the loaded bytes.
        if (end > block.limit() && block.limit() == MAX_SECTION) throw ArchiveRefusal(BLOCK_LIMIT, partial = true)
        require(end <= block.limit())
        return block.array().decodeToString(start, end)
    }

    private fun decode(item: Article, block: ByteBuffer, targets: MutableSet<String>? = null, earlier: Boolean = false): String {
        val raw = stored(item, block)
        if (!item.html) return raw
        val page = readable(raw)
        if (targets != null && page.selectFirst("base[href]") == null) {
            page.body().select("a[href]").take(256).forEach { anchor ->
                if (targets.size < 40) localTarget(item.key, anchor.attr("href"))?.let(targets::add)
            }
        }
        return if (earlier) earlierPageText(page) else pageText(page)
    }
}

internal fun readable(html: String): Document =
    Jsoup.parse(html).apply { select("script, style, nav, footer, .mw-editsection, .noprint").remove() }

private val blankLines = Regex("\\n{3,}")

// The text as it was taken from a page before blocks were kept apart. Only for checking what was saved then.
internal fun earlierPageText(page: Document): String =
    page.body().wholeText().lineSequence().map { it.trim() }.joinToString("\n").replace(blankLines, "\n\n").trim()
private val lineBlocks = ("p div li ul ol dl dt dd h1 h2 h3 h4 h5 h6 table caption thead tbody tfoot tr section article aside header " +
    "footer main blockquote pre figure figcaption hr address details summary center form fieldset").split(' ').toSet()
private val cells = setOf("td", "th")
private const val NONE = '\u0000'

// Text nodes are joined as written, so "H<sub>2</sub>O" stays one word. A line break is added only where
// two blocks would run their words together ("<p>bones</p><p>there</p>"), and a space between table cells.
// Zero-width spaces and soft hyphens are dropped: they are break hints inside a word, not part of it.
internal fun pageText(page: Document): String {
    val text = StringBuilder()
    var gap = NONE
    fun edge(node: Node) {
        when ((node as? Element)?.normalName()) {
            in lineBlocks -> gap = '\n'
            in cells -> if (gap == NONE) gap = ' '
        }
    }
    NodeTraversor.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            if (node is TextNode) {
                val words = node.wholeText.filterNot { it == '\u200B' || it == '\u00AD' }
                if (words.isEmpty()) return
                if (gap != NONE && text.isNotEmpty() && !text.last().isWhitespace() && !words[0].isWhitespace()) text.append(gap)
                gap = NONE
                text.append(words)
            } else if (node is Element && node.normalName() == "br") {
                text.append('\n')
                gap = NONE
            } else edge(node)
        }
        override fun tail(node: Node, depth: Int) = edge(node)
    }, page.body())
    return text.lineSequence().map { it.trim() }.joinToString("\n").replace(blankLines, "\n\n").trim()
}