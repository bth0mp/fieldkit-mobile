package com.bth0mp.fieldkit.mobile

import java.net.URL
import java.util.UUID

// The guides the app can fetch, bundled as assets/guides.tsv. docs/guide-sources.json holds the licence proof.
internal data class Guide(val id: String, val title: String, val category: String, val publisher: String,
                          val year: Int, val pages: Int, val scan: Boolean, val bytes: Long, val sha: String,
                          val url: String) {
    // Both come from the guide itself, so a downloaded copy is found on the shelf again with nothing else stored.
    val shelfId = UUID.nameUUIDFromBytes(sha.toByteArray()).toString()
    val shelfTitle = shelfTitle(title)
    val host: String = URL(url).host
    val size get() = megabyteLabel(bytes)
    val details get() = "$publisher · $year · " + (if (pages == 1) "1 page" else "$pages pages") + " · $size"

    // Describes the file to the shared model downloader: resume, size and SHA-256 checks work the same way.
    val transfer get() = LocalModel(title, "guides", "", id, bytes, sha)
}

// A title that PdfShelf accepts as part of a file name.
internal fun shelfTitle(title: String): String =
    title.map { if (it.isLetterOrDigit() || it in " _-.()") it else ' ' }.joinToString("")
        .replace(Regex(" +"), " ").trim().take(48).trim().ifEmpty { "Guide" }

internal fun parseGuides(lines: Sequence<String>): List<Guide> = lines.filter { it.isNotBlank() }.map { line ->
    val cells = line.split('\t')
    require(cells.size == 10 && cells[6] in setOf("text", "scan")) { "Bad guide line: $line" }
    Guide(cells[0], cells[1], cells[2], cells[3], cells[4].toInt(), cells[5].toInt(), cells[6] == "scan",
        cells[7].toLong(), cells[8], cells[9]).also {
        require(it.bytes in 1..PDF_BYTES && it.sha.matches(Regex("[a-f0-9]{64}")) && it.url.startsWith("https://")) {
            "Bad guide line: $line"
        }
    }
}.toList()

// Every word typed has to be in the title, publisher or category.
internal fun findGuides(guides: List<Guide>, query: String, category: String? = null): List<Guide> {
    val words = query.split(Regex("\\s+")).filter { it.isNotEmpty() }
    return guides.filter { guide ->
        val text = "${guide.title} ${guide.publisher} ${guide.category}"
        (category == null || guide.category == category) && words.all { text.contains(it, ignoreCase = true) }
    }
}
