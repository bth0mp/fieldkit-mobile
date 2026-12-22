package com.bth0mp.fieldkit.mobile

import java.io.*
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock

internal data class PdfBook(val file: File, val title: String) {
    val label get() = "$title · ${file.name.take(8)}"
}

internal const val PDF_BYTES = 32L * 1024 * 1024
internal const val PDF_BOOKS = 200
private val pdfWriter = ReentrantLock()
// Page text and removals take turns, so no text appears for a copy that is going. A new copy never waits for this.
private val pdfTextWriter = ReentrantLock()
internal fun <T> changingPdfText(change: () -> T): T {
    pdfTextWriter.lock()
    try { return change() } finally { pdfTextWriter.unlock() }
}
internal fun pdfTitle(value: String) = value.isNotBlank() && value.length <= 48 &&
    value.all { it.isLetterOrDigit() || it in " _-.()" }

internal class PdfShelf(private val dir: File, private val limit: Long = PDF_BYTES) {
    private val staging = File(dir, ".incoming")

    fun books(): List<PdfBook> {
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory)
        if (!pdfWriter.isHeldByCurrentThread && pdfWriter.tryLock()) {
            try { discardIncomplete() } finally { pdfWriter.unlock() }
        }
        return checkNotNull(dir.listFiles()).mapNotNull { file ->
            val title = file.nameWithoutExtension.drop(37)
            if (file.extension == "pdf" && pdfTitle(title) && file.isFile) PdfBook(file, title) else null
        }.sortedByDescending { it.file.lastModified() }
    }

    fun remove(book: PdfBook) {
        require(book in books())
        changingPdfText {
            // The searchable text goes first: a copy must never leave its text behind.
            val text = book.textFile
            check(!text.exists() || text.delete())
            check(book.file.delete())
        }
    }

    private fun discardIncomplete() {
        if (staging.exists()) check(staging.delete())
        // Someone is writing text now, so what is there is not left over.
        if (!pdfTextWriter.tryLock()) return
        try {
            val text = File(dir, PDF_TEXT_STAGING)
            if (text.exists()) check(text.delete())
            dir.listFiles { file -> file.extension == PDF_TEXT_FILE }?.forEach { if (!File(dir, it.nameWithoutExtension).exists()) it.delete() }
        } finally { pdfTextWriter.unlock() }
    }

    // A caller that names the id gets the copy already saved under it, never a second one.
    fun save(title: String, input: InputStream, id: String = UUID.randomUUID().toString(),
             checkpoint: () -> Unit): PdfBook {
        require(pdfTitle(title) && UUID.fromString(id).toString() == id)
        check(!pdfWriter.isHeldByCurrentThread && pdfWriter.tryLock())
        try {
            val shelved = books()
            shelved.firstOrNull { it.file.name.startsWith("$id-") }?.let { return it }
            check(shelved.size < PDF_BOOKS)
            discardIncomplete()
            val target = File(dir, "$id-$title.pdf")
            val buffer = ByteArray(32 * 1024)
            var total = 0L
            staging.outputStream().use { out ->
                while (true) {
                    checkpoint()
                    val n = input.read(buffer)
                    if (n == -1) break
                    total += n
                    require(n > 0 && total <= limit)
                    out.write(buffer, 0, n)
                }
                out.fd.sync()
            }
            val header = ByteArray(5)
            DataInputStream(staging.inputStream()).use { it.readFully(header) }
            require(header.contentEquals("%PDF-".toByteArray()))
            checkpoint()
            check(!target.exists() && staging.renameTo(target))
            return PdfBook(target, title)
        } finally {
            try { staging.delete() } finally { pdfWriter.unlock() }
        }
    }
}

internal const val PDF_EDGE = 1280
internal const val PDF_TEXT = 12000
internal const val PDF_BATCH = 12

internal fun pdfDimensions(width: Int, height: Int, edge: Int = PDF_EDGE): Pair<Int, Int> {
    require(width > 0 && height > 0 && edge in 1..SCAN_EDGE)
    val scale = edge.toDouble() / maxOf(width, height)
    return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
}

internal fun pdfText(parts: Sequence<String>): String = buildString {
    for (part in parts) {
        if (length >= PDF_TEXT) break
        if (isNotEmpty()) append('\n')
        append(part.take(PDF_TEXT - length))
    }
    if (lastOrNull()?.isHighSurrogate() == true) deleteCharAt(lastIndex)
}

internal fun pdfRange(start: Int, count: Int): IntRange {
    require(start in 1..count)
    return start..(start + minOf(count - start, PDF_BATCH - 1))
}

internal data class PdfHit(val page: Int, val excerpt: String)
internal data class PdfPixels(val width: Int, val height: Int, val bytes: ByteArray)

internal fun DataInputStream.pdfPixels(): PdfPixels {
    val w = readInt()
    val h = readInt()
    require(w in 1..SCAN_EDGE && h in 1..SCAN_EDGE)
    return PdfPixels(w, h, ByteArray(w * h * 4).also { readFully(it) })
}

internal fun DataInputStream.pdfHits(range: IntRange): List<PdfHit> {
    val size = readInt().also { require(it in 0..PDF_BATCH) }
    return List(size) {
        PdfHit(readInt().also { require(it in range) }, readUTF().also { require(it.length <= 210) })
    }
}

internal fun pdfSearch(start: Int, count: Int, query: String, read: (Int) -> String): List<PdfHit> {
    require(query.isNotBlank() && query.length <= 80)
    return pdfRange(start, count).mapNotNull { page ->
        val text = read(page).take(PDF_TEXT)
        val index = text.indexOf(query, ignoreCase = true)
        if (index < 0) null else PdfHit(page, text.substring(maxOf(0, index - 50), minOf(text.length, index + query.length + 80)))
    }
}
