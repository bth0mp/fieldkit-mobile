package com.bth0mp.fieldkit.mobile

import java.math.BigInteger
import java.security.MessageDigest
import java.util.concurrent.CancellationException

// These are comparisons against the current shelf, never paths or grants to open.
data class SourceLink(val key: String, val digest: String, val start: Int, val length: Int,
                      val edition: String = "", val cluster: Int = -1, val blob: Int = -1, val html: Boolean = false,
                      val pdfPage: Int? = null)

internal fun fingerprint(text: String) = BigInteger(1, MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray())).toString(16)

internal fun ShelfSource.document(title: String, body: String, archive: Archive? = null, item: Archive.Article? = null): Passage {
    val link = SourceLink(fingerprint(identity), fingerprint(body), 0, body.length,
        archive?.stamp().orEmpty(), item?.cluster ?: -1, item?.blob ?: -1, item?.html ?: false)
    return Passage(title, body, links = listOf(link))
}

internal fun String.readerRanges(focus: IntRange? = null): List<IntRange> = buildList {
    var start = 0
    while (start < length) {
        var end = minOf(length, start + 950)
        if (focus != null && start < focus.first) end = minOf(end, focus.first)
        // Never shorten the page containing a previously saved absolute span.
        if (end < length && end != focus?.first && start != focus?.first) {
            val space = (end - 1 downTo start + 475).firstOrNull { this@readerRanges[it].isWhitespace() }
            if (space != null) end = space + 1
        }
        if (end < length && this@readerRanges[end].isLowSurrogate() && end > start + 1) end--
        add(start until end)
        start = end
    }
}

internal fun Passage.slice(label: String, start: Int, end: Int): Passage {
    val link = links.singleOrNull()?.let { it.copy(start = it.start + start, length = end - start) }
    return copy(title = label, body = body.substring(start, end), links = listOfNotNull(link))
}

internal fun List<SourceLink>.encodeLinks() = joinToString(";") {
    "${it.key}:${it.digest}:${it.start}:${it.length}:${it.edition}:${it.cluster}:${it.blob}:${it.html}" +
        (it.pdfPage?.let { page -> ":$page" } ?: "")
}

private val hash = Regex("[0-9a-f]{1,64}")
internal fun decodeLinks(value: String): List<SourceLink> {
    if (value.length !in 1..768) return emptyList()
    val entries = value.split(';', limit = 4)
    if (entries.size > 3) return emptyList()
    return entries.map { entry ->
        val fields = entry.split(':', limit = 9)
        if (fields.size !in 8..9 || !hash.matches(fields[0]) || !hash.matches(fields[1])) return emptyList()
        val link = SourceLink(fields[0], fields[1], fields[2].toIntOrNull() ?: return emptyList(),
            fields[3].toIntOrNull() ?: return emptyList(), fields[4], fields[5].toIntOrNull() ?: return emptyList(),
            fields[6].toIntOrNull() ?: return emptyList(), fields[7].toBooleanStrictOrNull() ?: return emptyList())
        if (link.start !in 0..1_048_576 || link.length !in 1..950) return emptyList()
        if (link.edition.isEmpty()) {
            if (link.cluster != -1 || link.blob != -1 || link.html) return emptyList()
        } else if (!hash.matches(link.edition) || link.cluster < 0 || link.blob < 0) return emptyList()
        if (fields.size == 9) {
            val page = fields[8].toIntOrNull() ?: return emptyList()
            if (page < 1 || link.edition.isNotEmpty() || link.start + link.length > PDF_TEXT) return emptyList()
            link.copy(pdfPage = page)
        } else link
    }
}

internal sealed interface Original {
    data class Found(val body: String, val highlight: IntRange) : Original
    data object Changed : Original
    data object Unavailable : Original
}

internal class Citation(val link: SourceLink, val saved: String) {
    fun open(sources: List<ShelfSource>, checkActive: () -> Unit = {}): Original {
        checkActive()
        if (link.pdfPage != null) return Original.Unavailable
        val source = sources.singleOrNull { fingerprint(it.identity) == link.key } ?: return Original.Unavailable
        return verify(source, checkActive)
    }

    // Only an explicit Library choice can substitute for the recorded location.
    fun tryArchive(choice: ShelfSource, checkActive: () -> Unit = {}): Original {
        checkActive()
        if (link.pdfPage != null || link.edition.isEmpty() || choice.archive == null) return Original.Unavailable
        return verify(choice, checkActive)
    }

    private fun verify(source: ShelfSource, checkActive: () -> Unit): Original {
        if (saved.length != link.length || saved.length !in 1..950) return Original.Changed
        return try {
            val text = if (link.edition.isEmpty()) requireNotNull(source.text).invoke() else {
                val archive = requireNotNull(source.archive).invoke()
                val item = Archive.Article("", link.cluster, link.blob, link.html)
                archive.readCitation(item, link.edition, checkActive, link.digest) ?: return Original.Changed
            }
            checkActive()
            if (text.regionMatches(link.start, saved, 0, saved.length) && fingerprint(text) == link.digest &&
                !saved.first().isLowSurrogate() && !saved.last().isHighSurrogate())
                Original.Found(text, link.start until link.start + saved.length)
            else Original.Changed
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { Original.Unavailable }
        catch (_: OutOfMemoryError) { Original.Unavailable }
    }
}

// Use recorded lengths, not embedded [n] markers in untrusted text, to split a bundle.
internal fun Turn.citations(): List<Citation> {
    if (links.size != sourceCount || sourceCount !in 1..3 || excerpt.length > 950) return emptyList()
    var at = 0
    val parts = links.mapIndexed { i, link ->
        if (sourceCount > 1) {
            val prefix = (if (i == 0) "" else "\n\n") + "[${i + 1}] "
            if (!excerpt.startsWith(prefix, at)) return emptyList()
            at += prefix.length
        }
        if (link.length !in 1..(excerpt.length - at)) return emptyList()
        val saved = excerpt.substring(at, at + link.length)
        at += link.length
        Citation(link, saved)
    }
    return if (at == excerpt.length) parts else emptyList()
}
