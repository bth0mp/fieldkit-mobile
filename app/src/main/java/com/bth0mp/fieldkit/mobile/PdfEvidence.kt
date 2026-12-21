package com.bth0mp.fieldkit.mobile

import kotlinx.coroutines.*

private fun PdfBook.sourceKey() = fingerprint("pdf:${file.name}")
// Citations saved by this build use the page text and page size, so a renderer update does not change them.
private fun PdfResult.stamp(number: Int) = fingerprint("text:$number:$count:$pageWidth:$pageHeight:$text")
// Citations saved by earlier builds were stamped with the rendered pixels. They are still checked that way.
private fun PdfResult.renderStamp(number: Int) = fingerprint("$number:$count:$renderHash:$text")

internal fun pdfPassages(book: PdfBook, number: Int, page: PdfResult, query: String): List<Passage> {
    val text = page.text
    if (number !in 1..page.count || page.renderHash.isEmpty() || text.length > PDF_TEXT || text.isBlank() ||
        text.toByteArray().decodeToString() != text) return emptyList()
    val label = "${book.label} · page $number"
    val link = SourceLink(book.sourceKey(), page.stamp(number), 0, text.length, pdfPage = number)
    val document = Passage(label, text, links = listOf(link))
    if (query.isNotBlank()) {
        val hits = findGuide(document, query.trim())
        return if (hits.count == 0) emptyList() else listOf(hits.at(0).passage)
    }
    return text.readerRanges().map { range ->
        document.slice("$label · from character ${range.first + 1}", range.first, range.last + 1)
    }.filter { it.body.isNotBlank() }
}

internal data class PdfReturn(val original: Original, val page: PdfResult? = null)

internal suspend fun Citation.openPdf(books: List<PdfBook>, read: suspend (PdfBook, Int) -> PdfResult): PdfReturn {
    val unavailable = PdfReturn(Original.Unavailable)
    val number = link.pdfPage ?: return unavailable
    currentCoroutineContext().ensureActive()
    val book = books.singleOrNull { it.sourceKey() == link.key } ?: return unavailable
    return try {
        val page = read(book, number)
        currentCoroutineContext().ensureActive()
        if (number !in 1..page.count || page.text.length > PDF_TEXT || page.text.isBlank() || page.renderHash.isEmpty())
            return unavailable
        val stamped = link.digest == page.stamp(number) || link.digest == page.renderStamp(number)
        if (!stamped || saved.length != link.length ||
            !page.text.regionMatches(link.start, saved, 0, saved.length) || saved.isBlank() ||
            saved.first().isLowSurrogate() || saved.last().isHighSurrogate()) return PdfReturn(Original.Changed)
        PdfReturn(Original.Found(page.text, link.start until link.start + saved.length), page)
    } catch (_: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        unavailable
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { unavailable }
    catch (_: OutOfMemoryError) { unavailable }
}
