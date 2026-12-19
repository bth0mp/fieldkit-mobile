package com.bth0mp.fieldkit.mobile

internal const val FIND_LIMIT = 128
internal data class GuideMatch(val passage: Passage, val highlight: IntRange)

internal class GuideHits(private val guide: Passage, private val length: Int, private val offsets: IntArray,
                         val count: Int, val limited: Boolean) {
    fun at(index: Int): GuideMatch {
        require(count > 0)
        val body = guide.body
        val offset = offsets[((index % count) + count) % count]
        var start = (offset - (950 - length) / 2).coerceIn(0, (body.length - 950).coerceAtLeast(0))
        if (start > 0 && body[start].isLowSurrogate()) start++
        var end = minOf(body.length, start + 950)
        if (body[end - 1].isHighSurrogate()) end--
        val excerpt = guide.slice("${guide.title} · from character ${start + 1}", start, end)
        return GuideMatch(excerpt, (offset - start) until (offset - start + length))
    }
}

internal fun findGuide(guide: Passage, term: String, checkActive: () -> Unit = {}) =
    findInText(guide, term, FIND_LIMIT, checkActive)

internal fun findInText(guide: Passage, term: String, limit: Int = 950, checkActive: () -> Unit = {}): GuideHits {
    val offsets = IntArray(1000)
    var count = 0
    var i = 0
    var checked = 0
    if (term.length in 1..limit && term.isNotBlank() && !term.first().isLowSurrogate() && !term.last().isHighSurrogate()) {
        while (i <= guide.body.length - term.length) {
            if (checked++ % 4096 == 0) checkActive()
            if (guide.body.regionMatches(i, term, 0, term.length, ignoreCase = true)) {
                if (count == offsets.size) return GuideHits(guide, term.length, offsets, count, true)
                offsets[count++] = i
                i += term.length
            } else i++
        }
    }
    return GuideHits(guide, term.length, offsets, count, false)
}
