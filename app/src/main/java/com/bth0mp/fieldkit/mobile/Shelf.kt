package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException

internal class ShelfSource(val name: String, val text: (() -> String)? = null, val archive: (() -> Archive)? = null)
internal class ShelfHit(val book: String, val label: String, val read: () -> Passage)
internal class ShelfResult(val hits: List<ShelfHit>, val unavailable: List<String>, val limited: Boolean)

private fun guideMatch(book: String, body: String, term: String): ShelfHit? {
    val at = body.indexOf(term, ignoreCase = true)
    if (at < 0) return null
    // Center the match rather than splitting a search term at a reader page boundary.
    val start = (at - (950 - term.length) / 2).coerceIn(0, (body.length - 950).coerceAtLeast(0))
    val excerpt = Passage("$book · from character ${start + 1}", body.substring(start, minOf(body.length, start + 950)))
    val preview = body.substring((at - 24).coerceAtLeast(0), minOf(body.length, at + term.length + 55))
    return ShelfHit(book, preview.trim().replace(Regex("\\s+"), " ")) { excerpt }
}

internal fun searchShelf(sources: List<ShelfSource>, query: String, checkActive: () -> Unit = {}): ShelfResult {
    val term = query.trim()
    require(term.length <= 950)
    val hits = mutableListOf<ShelfHit>()
    val unavailable = mutableListOf<String>()
    var limited = false
    if (term.isNotEmpty()) for (source in sources) {
        checkActive()
        if (hits.size == 60) { limited = true; break }
        try {
            val book = source.name
            val archive = source.archive?.invoke()
            if (archive == null) {
                guideMatch(book, requireNotNull(source.text).invoke(), term)?.let { hits.add(it) }
            } else {
                val room = minOf(12, 60 - hits.size)
                val articles = archive.scanTitles(term, room + 1, checkActive)
                if (articles.size > room) limited = true
                for (item in articles.take(room)) {
                    hits.add(ShelfHit(book, item.name) {
                        Passage("${item.name} · $book", archive.read(item).also { require(it.isNotBlank()) })
                    })
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unavailable.add(source.name) }
    }
    return ShelfResult(hits, unavailable, limited)
}
