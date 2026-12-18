package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException

internal data class Evidence(val matches: List<Passage>, val unavailable: Int, val limited: Boolean)

internal fun localSources(notes: List<Note>, includeNotes: Boolean) = buildList {
    for (guide in guides) add(ShelfSource(guide.title, text = { guide.body }))
    if (includeNotes) for (note in notes) add(ShelfSource("Note ${note.id}", text = { note.text }))
}

private data class Candidate(val passage: Passage, val score: Int)
private val words = Regex("[\\p{L}\\p{N}]+")
private val filler = ("a an the is was were be been are do does did i my its me can could would should " +
    "of at from and to on for by in with about what how when where why who which this that it " +
    "give tell please explain use used using you your during if there").split(' ').toSet()

internal fun indexWords(text: String) = words.findAll(text).map { stem(it.value.lowercase()) }

private fun stem(word: String): String = when {
    word.length >= 6 && word.endsWith("sses") -> word.dropLast(2)
    word.length >= 5 && word.endsWith('s') && !word.endsWith("ss") && !word.endsWith("us") -> word.dropLast(1)
    else -> word
}

// Find a tight span of all question terms, even across reader page boundaries.
// Keep one contiguous, inspectable excerpt; never splice together unrelated lines.
private fun excerpt(title: String, body: String, terms: Set<String>, checkActive: () -> Unit): Candidate? {
    val last = mutableMapOf<String, Int>()
    var best = Int.MAX_VALUE
    var from = 0
    var to = 0
    var n = 0
    for (word in words.findAll(body)) {
        if (n++ % 256 == 0) checkActive()
        val term = stem(word.value.lowercase())
        if (term !in terms) continue
        last[term] = word.range.first
        if (last.size != terms.size) continue
        val start = last.values.min()
        val end = word.range.last + 1
        if (end - start < best) {
            best = end - start
            from = start
            to = end
        }
        if (terms.size == 1) break
    }
    if (best > 940) return null
    var start = ((from + to - 948) / 2).coerceIn(0, (body.length - 948).coerceAtLeast(0))
    var end = minOf(body.length, start + 948)
    if (start > 0 && body[start].isLowSurrogate()) start--
    if (end < body.length && body[end].isLowSurrogate()) end++
    val label = if (start == 0) title else "$title · from character ${start + 1}"
    return Candidate(Passage(label, body.substring(start, end)), 950 - best)
}

internal fun retrieve(question: String, sources: List<ShelfSource>, checkActive: () -> Unit = {}): Evidence {
    val terms = words.findAll(question.lowercase()).map { it.value }.filterNot { it in filler }.map(::stem).toSet()
    if (terms.isEmpty()) return Evidence(emptyList(), 0, false)
    var unavailable = 0
    var limited = false
    val best = mutableListOf<Candidate>()
    fun consider(title: String, body: String, bonus: Int = 0) {
        val candidate = excerpt(title, body, terms, checkActive) ?: return
        best.add(candidate.copy(score = candidate.score + bonus))
        best.sortByDescending { it.score }
        if (best.size > 3) { best.removeAt(3); limited = true }
    }
    for (source in sources) {
        checkActive()
        try {
            val archive = source.archive?.invoke()
            if (archive == null) {
                consider(source.name, requireNotNull(source.text).invoke())
                continue
            }
            val indexed = try { source.findBodies?.invoke(archive, terms) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { unavailable++; null }
            if (indexed != null) {
                if (indexed.limited) limited = true
                for (item in indexed.articles) {
                    checkActive()
                    try {
                        val bonus = if (item.name.lowercase() in terms) 100 else 0
                        consider("${item.name} · ${source.name}", archive.read(item), bonus)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { unavailable++ }
                }
                if (!indexed.limited) continue
            }
            // One directory pass. Keep only four articles per unindexed archive.
            val titles = mutableListOf<Pair<Archive.Article, Int>>()
            archive.scanTitles("", Int.MAX_VALUE, checkActive) { item, _ ->
                val tokens = words.findAll(item.name.lowercase()).map { stem(it.value) }.toSet()
                val overlap = tokens.count { it in terms }
                if (overlap > 0) {
                    val rank = overlap * 1000 - tokens.size
                    titles.add(item to rank)
                    titles.sortByDescending { it.second }
                    if (titles.size > 4) { titles.removeAt(4); limited = true }
                }
            }
            for ((item, _) in titles) {
                checkActive()
                if (indexed != null && item in indexed.articles) continue
                try {
                    val bonus = if (item.name.lowercase() in terms) 100 else 0
                    consider("${item.name} · ${source.name}", archive.read(item), bonus)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { unavailable++ }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unavailable++ }
    }
    return Evidence(best.map { it.passage }, unavailable, limited)
}