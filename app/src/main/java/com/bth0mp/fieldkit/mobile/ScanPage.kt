package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import java.security.MessageDigest
import java.util.UUID

internal const val SCAN_EDGE = 2048
internal const val SCAN_LINES = 256
internal const val SCAN_LIMIT = 48
private const val IMAGE_LIMIT = 18_000_000
private const val DECODE_EDGE = 2000

// A side outside 1 to 32,000 px is refused. There is no separate pixel-count limit.
internal fun scanTooLarge(width: Int, height: Int) = width !in 1..32000 || height !in 1..32000

// The largest power of two that keeps the long side at or above 2,000 px. The decoded long side stays below 4,000 px.
internal fun scanSample(width: Int, height: Int): Int {
    require(width in 1..32000 && height in 1..32000)
    var sample = 1
    while (maxOf(width, height) / (sample * 2) >= DECODE_EDGE) sample *= 2
    return sample
}

// A photo refused for a reason the user can act on. Its message is shown as it is.
internal class ScanRefusal(message: String) : IllegalArgumentException(message)

// Size of a decoded photo after it is scaled down to the scan edge. A smaller photo is not enlarged.
internal fun scanFit(width: Int, height: Int): Pair<Int, Int> {
    require(width in 1..32000 && height in 1..32000)
    val edge = maxOf(width, height)
    if (edge <= SCAN_EDGE) return width to height
    fun scaled(n: Int) = maxOf(1, (n.toLong() * SCAN_EDGE / edge).toInt())
    return scaled(width) to scaled(height)
}

// Maps a box on the oriented draft to the same area of the original photo file.
internal fun scanRegion(box: ScanBox, width: Int, height: Int, rawWidth: Int, rawHeight: Int, exif: Int): ScanBox {
    box.checkSize(width, height)
    require(rawWidth in 1..32000 && rawHeight in 1..32000)
    val (angle, mirror) = scanOrientation(exif)
    val swap = angle == 90 || angle == -90
    val orientedWidth = if (swap) rawHeight else rawWidth
    val orientedHeight = if (swap) rawWidth else rawHeight
    val xs = mutableListOf<Double>()
    val ys = mutableListOf<Double>()
    for (x in listOf(box.left, box.right)) for (y in listOf(box.top, box.bottom)) {
        var dx = x * orientedWidth.toDouble() / width - orientedWidth / 2.0
        val dy = y * orientedHeight.toDouble() / height - orientedHeight / 2.0
        if (mirror) dx = -dx
        // Undo the quarter turn that the orientation applied to the original pixels.
        val (ux, uy) = when (angle) { 90 -> dy to -dx; -90 -> -dy to dx; 180 -> -dx to -dy; else -> dx to dy }
        xs += ux + rawWidth / 2.0
        ys += uy + rawHeight / 2.0
    }
    val left = kotlin.math.floor(xs.min()).toInt().coerceIn(0, rawWidth - 1)
    val top = kotlin.math.floor(ys.min()).toInt().coerceIn(0, rawHeight - 1)
    val right = kotlin.math.ceil(xs.max()).toInt().coerceIn(left + 1, rawWidth)
    val bottom = kotlin.math.ceil(ys.max()).toInt().coerceIn(top + 1, rawHeight)
    return ScanBox(left, top, right, bottom)
}

// The whole photo after its EXIF orientation, in pixels of the oriented photo.
internal fun scanOriented(rawWidth: Int, rawHeight: Int, exif: Int): ScanBox {
    val (angle, _) = scanOrientation(exif)
    val swap = angle == 90 || angle == -90
    return if (swap) ScanBox(0, 0, rawHeight, rawWidth) else ScanBox(0, 0, rawWidth, rawHeight)
}

// Maps a box on a draft that shows `shown` of the oriented photo to the same area of the oriented photo.
internal fun scanWindow(shown: ScanBox, width: Int, height: Int, box: ScanBox): ScanBox {
    box.checkSize(width, height)
    val sx = (shown.right - shown.left).toDouble() / width
    val sy = (shown.bottom - shown.top).toDouble() / height
    val left = kotlin.math.floor(shown.left + box.left * sx).toInt().coerceIn(shown.left, shown.right - 1)
    val top = kotlin.math.floor(shown.top + box.top * sy).toInt().coerceIn(shown.top, shown.bottom - 1)
    val right = kotlin.math.ceil(shown.left + box.right * sx).toInt().coerceIn(left + 1, shown.right)
    val bottom = kotlin.math.ceil(shown.top + box.bottom * sy).toInt().coerceIn(top + 1, shown.bottom)
    return ScanBox(left, top, right, bottom)
}

// A crop lost the photo copy it had. A rotate or straighten drops the copy on purpose, so it is not a fallback.
internal fun scanCropFellBack(hadSource: Boolean, keptSource: Boolean, rotate: Boolean, degrees: Float) =
    hadSource && !keptSource && !rotate && degrees == 0f

internal fun straightenScale(width: Int, height: Int, degrees: Float): Float {
    require(width in 1..SCAN_EDGE && height in 1..SCAN_EDGE && degrees in -15f..15f)
    val angle = Math.toRadians(kotlin.math.abs(degrees.toDouble()))
    val c = kotlin.math.cos(angle)
    val s = kotlin.math.sin(angle)
    return minOf(width / (width * c + height * s), height / (height * c + width * s)).toFloat()
}

internal fun scanOrientation(exif: Int) = when (exif) {
    3, 4 -> 180
    5, 6 -> 90
    7, 8 -> -90
    else -> 0
} to (exif in listOf(2, 4, 5, 7))

internal data class ScanBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    fun checkSize(width: Int, height: Int) {
        require(left in 0 until right && top in 0 until bottom && right <= width && bottom <= height)
    }
}

internal data class ScanLine(val box: ScanBox, val raw: String, val confidence: Int,
                             val edit: String? = null, val checked: Boolean = false, val unclear: Boolean = false) {
    val value get() = edit ?: raw
    val approved get() = if (unclear) "[unclear]" else value.trim()
    val needsCheck get() = confidence < 85 || raw.any(Char::isDigit) || value.any(Char::isDigit)
    val pending get() = !unclear && (value.isBlank() || needsCheck && !checked)
    fun revise(text: String) = copy(edit = text.takeUnless { it == raw }, checked = false, unclear = false)
}

internal fun DataInputStream.scanBlocks(width: Int, height: Int): List<ScanLine> {
    var total = 0
    return List(readInt().also { require(it in 0..SCAN_LINES) }) {
        val box = ScanBox(readInt(), readInt(), readInt(), readInt())
        box.checkSize(width, height)
        val raw = readUTF()
        total += raw.length + 1
        require(raw.isNotBlank() && total <= PDF_TEXT)
        ScanLine(box, raw, 100)
    }
}

internal fun ScanPage.matches(query: String): List<IntRange> {
    val text = body
    if (query.isBlank()) return text.readerRanges().filter { text.substring(it).isNotBlank() }
    if (query.length > 950 || query.first().isLowSurrogate() || query.last().isHighSurrogate()) return emptyList()
    return buildList {
        var start = 0
        while (size < 1000) {
            val at = text.indexOf(query, start, true)
            if (at < 0) break
            add(at until at + query.length)
            start = at + query.length
        }
    }
}

// What Ask attaches. A match brings the text around it, never only the searched words.
internal fun ScanEntry.passage(query: String, index: Int): Passage = document.let { doc ->
    if (query.isNotBlank()) findInText(doc, query).at(index).passage
    else page.matches(query)[index].let { doc.slice(doc.title, it.first, it.last + 1) }
}

internal data class ScanPdf(val name: String, val number: Int, val digest: String) {
    init { require(number > 0 && '/' !in name && '\\' !in name && name !in listOf(".", "..")) }
    // An empty name denotes a one-page snapshot, not a live link to a picker URI.
    fun current(root: File) = name.isNotEmpty() && runCatching { scanDigest(File(root, name)) == digest }.getOrDefault(false)
}

// A local label distinguishes new photos without copying a provider's filename into chat.
// It is editable and never used as the identity for relinking or citation checks.
internal fun photoPage(width: Int, height: Int) =
    ScanPage("Scan ${UUID.randomUUID().toString().takeLast(12)}", width, height, "Photo", emptyList())

internal data class ScanPage(val title: String, val width: Int, val height: Int, val kind: String,
                             val lines: List<ScanLine>, val pdf: ScanPdf? = null) {
    init {
        require(width in 1..SCAN_EDGE && height in 1..SCAN_EDGE && title.length <= 64 && kind.length <= 24)
        require(lines.size <= SCAN_LINES && lines.sumOf { it.raw.length } <= PDF_TEXT && lines.sumOf { it.value.length } <= PDF_TEXT)
        lines.forEach { it.box.checkSize(width, height); require(it.confidence in 0..100) }
    }
    val body get() = lines.joinToString(" ") { it.approved }
    val ready get() = title.isNotBlank() && lines.isNotEmpty() && lines.none { it.pending } && body.length <= PDF_TEXT &&
        body.toByteArray().decodeToString() == body
    val label get() = "$kind · ${title.trim()}" + (pdf?.let { " · p. ${it.number}" } ?: "") +
        (if (lines.any { it.edit != null }) " · edited" else "") + (if (lines.any { it.unclear }) " · unclear" else "")
}

private fun ByteArray.hexDigest() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
internal fun scanDigest(file: File, checkpoint: () -> Unit = {}): String {
    require(file.length() in 1..PDF_BYTES)
    val hash = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            checkpoint()
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(n > 0 && total <= PDF_BYTES)
            hash.update(buffer, 0, n)
        }
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

internal class ScanEntry(val dir: File, val page: ScanPage, val hash: String, val stale: Boolean) {
    val picture = File(dir, "$hash.png")
    val source = ShelfSource((if (stale) "Stale PDF · " else "") + page.label, text = { page.body }, identity = "scan:${dir.name}")
    val document get() = source.document(source.name, page.body)
    fun image(): ByteArray {
        require(picture.length() in 1..IMAGE_LIMIT.toLong())
        return picture.readBytes().also { require(it.hexDigest() == hash) }
    }
    fun regions(citation: Citation): List<ScanBox> {
        val original = citation.open(listOf(source)) as? Original.Found ?: return emptyList()
        var offset = 0
        return page.lines.mapNotNull {
            val start = offset
            offset += it.approved.length + 1
            it.box.takeIf { start <= original.highlight.last && offset - 1 > original.highlight.first }
        }
    }
}

// Immutable directories: the source ID pins the entire record, including image digest,
// original recognition, corrected text, PDF edition and coordinates. Only Save publishes.
internal class ScanStore(private val root: File, private val books: File = File(root, "pdf-v1")) {
    private val draft = File(root, ".draft")
    private val staging = File(root, ".saving")
    private fun folders() = if (!root.exists()) emptyList() else checkNotNull(root.listFiles()).filter { it.isDirectory && it.name.startsWith("page-") }
    fun entries(onBroken: () -> Unit = {}): List<ScanEntry> {
        val editions = mutableMapOf<String, Boolean>()
        return folders().sortedByDescending { it.lastModified() }.take(SCAN_LIMIT).mapNotNull { dir ->
            try {
                read(dir) { pdf -> pdf.name.isNotEmpty() && !editions.getOrPut(pdf.name + pdf.digest) { pdf.current(books) } }
            } catch (_: Exception) { onBroken(); null }
        }
    }
    fun find(key: String): ScanEntry? = folders().singleOrNull { fingerprint("scan:${it.name}") == key }
        ?.let { dir -> read(dir) { it.name.isNotEmpty() && !it.current(books) } }
    // Scans are not among the Library files, so a check of saved citations looks them up here.
    fun cited(links: List<SourceLink>): List<ShelfSource> = links.map { it.key }.distinct()
        .mapNotNull { key -> runCatching { find(key) }.getOrNull()?.source }
    fun restore(): ScanEntry? = if (File(draft, "record").exists()) read(draft) { false } else null
    fun discard() { check(draft.deleteRecursively()) }
    fun remove(entry: ScanEntry) {
        require(entry.dir in folders())
        check(entry.dir.deleteRecursively())
    }
    fun save(page: ScanPage, image: ByteArray, checkpoint: () -> Unit = {}): ScanEntry {
        require(page.ready && folders().size < SCAN_LIMIT)
        check(staging.deleteRecursively())
        try {
            val hash = write(staging, page, image)
            val target = File(root, "page-${UUID.randomUUID()}-$hash")
            checkpoint()
            check(!target.exists() && staging.renameTo(target))
            return read(target) { it.name.isNotEmpty() && !it.current(books) }
        } finally { staging.deleteRecursively() }
    }
    private var lastPixels = java.lang.ref.WeakReference<ByteArray>(null)
    private var lastDigest = ""
    fun keep(page: ScanPage, image: ByteArray) { write(draft, page, image) }
    private fun write(dir: File, page: ScanPage, image: ByteArray): String {
        require(image.size in 1..IMAGE_LIMIT)
        check(dir.isDirectory || dir.mkdirs())
        // Editing a line reuses immutable draft PNG bytes. Do not rehash several MiB per key.
        val hash = if (dir == draft && lastPixels.get() === image) lastDigest else image.hexDigest()
        if (dir == draft) {
            lastPixels = java.lang.ref.WeakReference(image)
            lastDigest = hash
        }
        val picture = File(dir, "$hash.png")
        if (!picture.exists()) {
            val temp = File(dir, "pixels.tmp")
            temp.outputStream().use { it.write(image); it.fd.sync() }
            check(temp.renameTo(picture))
        }
        val temp = File(dir, "record.tmp")
        temp.outputStream().use { file ->
            val out = DataOutputStream(file.buffered())
            with(out) {
                writeUTF(hash); writeUTF(page.title); writeInt(page.width); writeInt(page.height); writeUTF(page.kind)
                writeBoolean(page.pdf != null)
                page.pdf?.let { writeUTF(it.name); writeInt(it.number); writeUTF(it.digest) }
                writeInt(page.lines.size)
                for (line in page.lines) {
                    with(line.box) { writeInt(left); writeInt(top); writeInt(right); writeInt(bottom) }
                    writeUTF(line.raw); writeInt(line.confidence); writeBoolean(line.edit != null)
                    line.edit?.let { writeUTF(it) }
                    writeBoolean(line.checked); writeBoolean(line.unclear)
                }
                flush(); file.fd.sync()
            }
        }
        val version = scanDigest(temp)
        Files.move(temp.toPath(), File(dir, "record").toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        dir.listFiles()?.filter { it.extension == "png" && it != picture }?.forEach { it.delete() }
        return version
    }
    private fun read(dir: File, stale: (ScanPdf) -> Boolean): ScanEntry {
        val record = File(dir, "record")
        require(record.length() in 1..128000L && (dir == draft || dir.name.endsWith("-${scanDigest(record)}")))
        return DataInputStream(record.inputStream().buffered()).use {
            with(it) {
                val hash = readUTF().also { value -> require(value.matches(Regex("[0-9a-f]{64}"))) }
                val title = readUTF(); val width = readInt(); val height = readInt(); val kind = readUTF()
                val pdf = if (readBoolean()) ScanPdf(readUTF(), readInt(), readUTF()) else null
                val lines = List(readInt().also { n -> require(n in 0..SCAN_LINES) }) {
                    ScanLine(ScanBox(readInt(), readInt(), readInt(), readInt()), readUTF(), readInt(),
                        if (readBoolean()) readUTF() else null, readBoolean(), readBoolean())
                }
                val page = ScanPage(title, width, height, kind, lines, pdf)
                require(read() == -1 && (dir == draft || page.ready))
                ScanEntry(dir, page, hash, pdf?.let(stale) == true)
            }
        }
    }
}
