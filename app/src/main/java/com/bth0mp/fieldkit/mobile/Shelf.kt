package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException

internal data class BodyMatches(val articles: List<Archive.Article>, val limited: Boolean)
internal class ShelfSource(val name: String, val text: (() -> String)? = null, val archive: (() -> Archive)? = null,
                           val findBodies: ((Archive, Set<String>) -> BodyMatches?)? = null, val identity: String = "copy:$name",
                           val phrase: ((Archive, List<String>, Int) -> PhrasePage?)? = null,
                           // Reads a PDF as one document per page, in order, without holding them all. The first
                           // function sees the text of a page and says whether the page is wanted.
                           val pages: (((String) -> Boolean, (Passage) -> Unit) -> Unit)? = null,
                           // Pages of that PDF whose text could not be read, so no search can be complete.
                           val unread: Int = 0)
internal class ShelfHit(val source: ShelfSource, val label: String, val preview: String? = null, val read: () -> Passage) {
    val book get() = source.name
}
// Articles read per archive for one page of results. Each one is opened and checked against the original.
internal const val PHRASE_BATCH = 12
// Matching pages listed for one PDF.
private const val PDF_PAGE_HITS = 12
internal fun pageCount(count: Int) = if (count == 1) "1 page" else "$count pages"
internal data class PhrasePage(val articles: List<Archive.Article>, val after: Int?, val skipped: Int)
internal fun phrasePage(rows: List<Pair<Int, Archive.Article>>, skipped: Int) = PhrasePage(
    rows.take(PHRASE_BATCH).map { it.second },
    if (rows.size > PHRASE_BATCH) rows[PHRASE_BATCH - 1].first else null, skipped)

internal fun phraseExpression(tokens: List<String>) = tokens.joinToString(" ", "\"", "\"") { it.replace("\"", "\"\"") }

// Keep only the direct and redirect destinations already displayed for this file.
internal data class ShelfCursor(val file: Int = 0, val after: Int = 0, val edition: String = "",
    val titles: Set<Archive.Article> = emptySet())
internal class ShelfResult(val hits: List<ShelfHit>, val unavailable: List<String>,
    val gaps: List<String>, val next: ShelfCursor?) {
    val limited get() = gaps.isNotEmpty() || next != null || unavailable.isNotEmpty()
}

// The index folds plurals, but a literal search must still match the complete words.
internal fun articleOffset(body: String, term: String, from: Int = 0): Int {
    if (term.isEmpty()) return -1
    val left = Character.isLetterOrDigit(term.codePointAt(0))
    val right = Character.isLetterOrDigit(term.codePointBefore(term.length))
    var at = body.indexOf(term, from, ignoreCase = true)
    while (at >= 0) {
        val end = at + term.length
        if ((!left || at == 0 || !Character.isLetterOrDigit(body.codePointBefore(at))) &&
            (!right || end == body.length || !Character.isLetterOrDigit(body.codePointAt(end)))) return at
        at = body.indexOf(term, at + 1, ignoreCase = true)
    }
    return -1
}

// Whole-word matches that do not overlap.
internal fun articleMatches(body: String, term: String): Int {
    var count = 0
    var at = articleOffset(body, term)
    while (at >= 0) {
        count++
        at = articleOffset(body, term, at + term.length)
    }
    return count
}

internal fun guideMatch(document: Passage, term: String, source: ShelfSource, whole: Boolean = false): ShelfHit? {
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
    val excerpt = (if (source.archive == null && source.pages == null) source.document(book, body) else document).slice(title, start, stop)
    // Prefer the matching line; trim long context at spaces, not mid-word.
    val end = at + term.length
    val before = body.substring(maxOf(0, at - 56), at).substringAfterLast('\n')
    val after = body.substring(end, minOf(body.length, end + 72)).substringBefore('\n')
    val left = if (before.length == 56 && at > 56) "… " + before.substringAfter(' ', "") else before
    val right = if (after.length == 72 && end + 72 < body.length) after.substringBeforeLast(' ', "") + "…" else after
    val preview = left + body.substring(at, end) + right
    return ShelfHit(source, preview.trim().replace(Regex("\\s+"), " ")) { excerpt }
}

internal fun searchShelf(sources: List<ShelfSource>, query: String, checkActive: () -> Unit = {}) =
    shelfPage(sources, query, ShelfCursor(), checkActive)

internal fun shelfPage(sources: List<ShelfSource>, query: String, cursor: ShelfCursor,
                       checkActive: () -> Unit = {}): ShelfResult {
    val term = query.trim()
    require(term.length <= 950)
    val tokens = indexWords(term).toList()
    val hits = mutableListOf<ShelfHit>()
    val unavailable = mutableListOf<String>()
    val gaps = mutableListOf<String>()
    var next: ShelfCursor? = null
    if (term.isNotEmpty()) for (i in cursor.file until sources.size) {
        checkActive()
        val source = sources[i]
        val book = source.name
        val file = "${i + 1}. $book"
        if (i - cursor.file >= 32 || hits.size > 60 - (if (source.pages != null) PDF_PAGE_HITS else if (source.archive == null) 1 else 24)) {
            next = ShelfCursor(i)
            break
        }
        try {
            if (source.pages != null) {
                var matched = 0
                val found = mutableListOf<ShelfHit>()
                val contents = mutableListOf<ShelfHit>()
                source.pages.invoke({ body -> checkActive(); body.contains(term, ignoreCase = true) }) { page ->
                    val hit = guideMatch(page, term, source) ?: return@invoke
                    matched++
                    // A contents page only points to the others, so it comes after them.
                    val group = if (listing(page.body)) contents else found
                    if (group.size < PDF_PAGE_HITS) group.add(ShelfHit(source, "Page ${page.links.single().pdfPage}", hit.label, hit.read))
                }
                hits.addAll((found + contents).take(PDF_PAGE_HITS))
                if (source.unread > 0) gaps.add("$file · ${pageCount(source.unread)} could not be read in full")
                val more = matched - PDF_PAGE_HITS
                if (more > 0) gaps.add("$file · ${if (more == 1) "1 more page matches" else "$more more pages match"}; use a longer phrase")
                continue
            }
            val archive = source.archive?.invoke()
            if (archive == null) {
                guideMatch(Passage(book, requireNotNull(source.text).invoke()), term, source)?.let(hits::add)
                continue
            }
            val edition = archive.stamp()
            val resume = cursor.takeIf { it.file == i && it.after > 0 }
            if (resume != null) check(resume.edition == edition)
            val titles = resume?.titles ?: run {
                var skippedAlias = false
                val found = archive.scanTitles(term, 13, checkActive, aliases = true, keepKeys = false,
                    aliasesLimited = { skippedAlias = true })
                if (skippedAlias) gaps.add("$file · some redirects unchecked")
                if (found.size > 12) gaps.add("$file · titles after 12 not shown; open Titles only for more")
                found.take(12).map { item ->
                    hits.add(ShelfHit(source, item.label) {
                        val fresh = requireNotNull(archive.readCitation(item, edition, {}))
                        require(fresh.isNotBlank())
                        source.document("${item.name} · $book", fresh, archive, item)
                    })
                    item.copy(alias = null)
                }.toSet()
            }
            if (tokens.size !in 1..32 || tokens.any { it.length > 128 }) {
                gaps.add("$file · text unchecked; use 1–32 words of up to 128 characters")
                continue
            }
            val after = resume?.after ?: 0
            val page = if (source.phrase != null) source.phrase.invoke(archive, tokens, after)
            else source.findBodies?.invoke(archive, tokens.toSet())?.let {
                if (it.limited) gaps.add("$file · some candidates unchecked")
                PhrasePage(it.articles, null, 0)
            }
            if (page == null) {
                gaps.add("$file · article text unchecked; open the archive to index it")
                continue
            }
            if (page.skipped > 0) gaps.add("$file · ${page.skipped} articles skipped during indexing")
            // The index returns articles in archive order. Within the page, the ones that say it most come first.
            val found = mutableListOf<Pair<Int, ShelfHit>>()
            for (item in page.articles) {
                checkActive()
                if (item in titles) continue
                val title = "${item.name} · $book"
                val body = try { requireNotNull(archive.readCitation(item, edition, checkActive)) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { gaps.add("$file · unreadable: ${item.name}"); continue }
                val excerpt = guideMatch(Passage(title, body), term, source, whole = true)?.label ?: continue
                val count = articleMatches(body, term)
                found.add(count to ShelfHit(source, item.name, if (count > 1) "$count matches · $excerpt" else excerpt) {
                    val fresh = requireNotNull(archive.readCitation(item, edition, {}))
                    val document = source.document(title, fresh, archive, item)
                    requireNotNull(guideMatch(document, term, source, whole = true)).read()
                })
            }
            found.sortedByDescending { it.first }.mapTo(hits) { it.second }
            if (page.after != null) {
                check(page.after > after)
                next = ShelfCursor(i, page.after, edition, titles)
                break
            }
        } catch (e: CancellationException) { throw e }
        // A format the reader cannot use is named with its reason: checking access or rebuilding would not help.
        catch (e: ArchiveRefusal) { if (e.partial) unavailable.add(book) else gaps.add("$file · ${e.reason}") }
        catch (_: Exception) { unavailable.add(book) }
    }
    checkActive()
    return ShelfResult(hits, unavailable, gaps, next)
}