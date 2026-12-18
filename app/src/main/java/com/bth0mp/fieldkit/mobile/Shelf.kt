package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException

internal data class BodyMatches(val articles: List<Archive.Article>, val limited: Boolean)
internal class ShelfSource(val name: String, val text: (() -> String)? = null, val archive: (() -> Archive)? = null,
                           val findBodies: ((Archive, Set<String>) -> BodyMatches?)? = null, val identity: String = "copy:$name")
internal class ShelfHit(val source: ShelfSource, val label: String, val preview: String? = null, val read: () -> Passage) {
    val book get() = source.name
}
internal class ShelfResult(val hits: List<ShelfHit>, val unavailable: List<String>, val limited: Boolean)

// The index folds plurals, but a literal search must still match the complete words.
internal fun articleOffset(body: String, term: String): Int {
    if (term.isEmpty()) return -1
    val left = Character.isLetterOrDigit(term.codePointAt(0))
    val right = Character.isLetterOrDigit(term.codePointBefore(term.length))
    var at = body.indexOf(term, ignoreCase = true)
    while (at >= 0) {
        val end = at + term.length
        if ((!left || at == 0 || !Character.isLetterOrDigit(body.codePointBefore(at))) &&
            (!right || end == body.length || !Character.isLetterOrDigit(body.codePointAt(end)))) return at
        at = body.indexOf(term, at + 1, ignoreCase = true)
    }
    return -1
}

private fun guideMatch(document: Passage, term: String, source: ShelfSource, whole: Boolean = false): ShelfHit? {
    val book = document.title
    val body = document.body
    val at = if (whole) articleOffset(body, term) else body.indexOf(term, ignoreCase = true)
    if (at < 0) return null
    // Center the match rather than splitting a search term at a reader page boundary.
    var start = (at - (950 - term.length) / 2).coerceIn(0, (body.length - 950).coerceAtLeast(0))
    if (start > 0 && body[start].isLowSurrogate()) start++
    var stop = minOf(body.length, start + 950)
    if (body[stop - 1].isHighSurrogate()) stop--
    val title = if (body.length <= 950) book else "$book · from character ${start + 1}"
    // Archive reads already carry their edition and article coordinates.
    val excerpt = (if (source.archive == null) source.document(book, body) else document).slice(title, start, stop)
    // Prefer the matching line; trim long context at spaces, not mid-word.
    val end = at + term.length
    val before = body.substring(maxOf(0, at - 56), at).substringAfterLast('\n')
    val after = body.substring(end, minOf(body.length, end + 72)).substringBefore('\n')
    val left = if (before.length == 56 && at > 56) "… " + before.substringAfter(' ', "") else before
    val right = if (after.length == 72 && end + 72 < body.length) after.substringBeforeLast(' ', "") + "…" else after
    val preview = left + body.substring(at, end) + right
    return ShelfHit(source, preview.trim().replace(Regex("\\s+"), " ")) { excerpt }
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
                guideMatch(Passage(book, requireNotNull(source.text).invoke()), term, source = source)?.let { hits.add(it) }
            } else {
                val room = minOf(12, 60 - hits.size)
                val ceiling = hits.size + room
                val articles = archive.scanTitles(term, room + 1, checkActive, aliases = true, keepKeys = false,
                    aliasesLimited = { limited = true })
                if (articles.size > room) limited = true
                for (item in articles.take(room)) {
                    hits.add(ShelfHit(source, item.label) {
                        source.document("${item.name} · $book", archive.read(item).also { require(it.isNotBlank()) }, archive, item)
                    })
                }
                val indexed = source.findBodies?.invoke(archive, indexWords(term).toSet()) ?: continue
                if (indexed.limited) limited = true
                for (item in indexed.articles) {
                    checkActive()
                    if (articles.any { it.copy(alias = null) == item }) continue
                    if (hits.size >= ceiling) { limited = true; break }
                    val title = "${item.name} · $book"
                    val preview = guideMatch(Passage(title, archive.read(item)), term, source, whole = true)?.label ?: continue
                    hits.add(ShelfHit(source, item.name, preview) {
                        val document = source.document(title, archive.read(item), archive, item)
                        requireNotNull(guideMatch(document, term, source, whole = true)).read()
                    })
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unavailable.add(source.name) }
    }
    return ShelfResult(hits, unavailable, limited)
}