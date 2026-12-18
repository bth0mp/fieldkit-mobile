package com.bth0mp.fieldkit.mobile

import java.net.URLDecoder

private fun safePart(part: String) = part.isNotBlank() && part != "." && part != ".." &&
    part.none { it in "/\\:?#%\uFFFD" || it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }

// Construct a directory key, never a URI or file path. Decode one component at a time.
internal fun localTarget(base: String, href: String): String? {
    if (base.length !in 3..512 || base[0] !in "AC" || base[1] != '/' || href.length !in 1..512) return null
    val path = href.substringBefore('#')
    if (path.isBlank() || path.startsWith('/') || path.endsWith('/') || path != path.trim()) return null
    val parts = base.split('/').toMutableList()
    if (!parts.all(::safePart)) return null
    parts.removeAt(parts.lastIndex)
    for (part in path.split('/')) when (part) {
        "." -> continue
        ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
        else -> {
            val decoded = try { URLDecoder.decode(part.replace("+", "%2B"), "UTF-8") }
                catch (_: IllegalArgumentException) { return null }
            if (!safePart(decoded)) return null
            parts.add(decoded)
        }
    }
    if (parts.size < 2 || parts.first() != base.take(1) || path.substringAfterLast('/') in listOf(".", "..")) return null
    return parts.joinToString("/").takeIf { it != base && it.length <= 512 }
}

internal class ArticlePage(val item: Archive.Article, val document: Passage, val targets: Set<String>,
                          val previous: ArticlePage?) {
    val depth: Int = (previous?.depth ?: 0) + 1
    val edition get() = document.links.single().edition
    var filter = ""
    var row = 0
    var offset = 0
}

internal fun Archive.reader(source: ShelfSource, item: Archive.Article, edition: String,
                            previous: ArticlePage? = null): ArticlePage = try {
    require(stamp() == edition)
    val targets = linkedSetOf<String>()
    val body = readText(item, targets)
    require(body.isNotBlank())
    val document = source.document("${item.name} · ${source.name}", body, this, item)
    require(document.links.single().edition == edition)
    ArticlePage(item, document, targets, previous)
} catch (e: OutOfMemoryError) {
    throw java.io.IOException("Not enough memory to read article", e)
}

internal fun Archive.follow(source: ShelfSource, from: ArticlePage, target: String,
                            checkActive: () -> Unit): ArticlePage {
    checkActive()
    require(from.depth < 4 && target in from.targets && stamp() == from.edition)
    val item = requireNotNull(exact(target, checkActive))
    require(item.key != from.item.key)
    checkActive()
    return reader(source, item, from.edition, from).also { checkActive() }
}
