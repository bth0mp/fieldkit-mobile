package com.bth0mp.fieldkit.mobile

import java.util.concurrent.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal sealed interface SearchTrial {
    data object Empty : SearchTrial
    data object NoHit : SearchTrial
    data object Unreadable : SearchTrial
    data object Changed : SearchTrial
    data object CannotOpen : SearchTrial
    data class Opened(val book: String, val sample: String) : SearchTrial
}

// Private copies only: even a read of a linked file can contact its provider.
internal fun trySearch(sources: List<ShelfSource>, query: String, checkActive: () -> Unit = {}): SearchTrial {
    require(query.length <= 64 && query.isNotBlank())
    val term = query.trim()
    val copies = sources.filter { it.identity.startsWith("copy:") }
    val sample = copies.filter { it.text != null }.take(5) + copies.filter { it.archive != null }.take(1)
    if (sample.isEmpty()) return SearchTrial.Empty
    var unreadable = false
    for (source in sample) {
        checkActive()
        try {
            val shelf = listOf(source)
            val archive = source.archive?.invoke()
            val passage = if (archive == null) {
                val search = searchShelf(shelf, term, checkActive)
                if (search.unavailable.isNotEmpty()) unreadable = true
                search.hits.firstOrNull()?.read() ?: continue
            } else {
                val article = archive.sampleTitle(term, checkActive) ?: continue
                checkActive()
                val body = try { archive.read(article) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { return SearchTrial.CannotOpen }
                if (body.isBlank()) return SearchTrial.CannotOpen
                val end = if (body.length > 950 && body[950].isLowSurrogate()) 949 else minOf(950, body.length)
                source.document(article.name, body, archive, article).slice("${article.name} · ${source.name}", 0, end)
            }
            checkActive()
            val citation = Citation(passage.links.single(), passage.body)
            return when (val fresh = citation.open(shelf, checkActive)) {
                Original.Changed -> SearchTrial.Changed
                Original.Unavailable -> SearchTrial.CannotOpen
                is Original.Found -> SearchTrial.Opened(passage.title, fresh.body.substring(fresh.highlight))
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unreadable = true }
    }
    return if (unreadable) SearchTrial.Unreadable else SearchTrial.NoHit
}

internal sealed interface ReplyTrial {
    data object Missing : ReplyTrial
    data object Unsupported : ReplyTrial
    data object Memory : ReplyTrial
    data object Busy : ReplyTrial
    data object Failed : ReplyTrial
    data class Output(val result: PhoneResult) : ReplyTrial
}

internal suspend fun tryReply(model: LocalModel?, fit: Fit, idle: Boolean,
                              measure: suspend (LocalModel) -> PhoneResult): ReplyTrial {
    currentCoroutineContext().ensureActive()
    if (model == null) return ReplyTrial.Missing
    if (!model.isGgufChat()) return ReplyTrial.Unsupported
    if (!fit.allowed) return ReplyTrial.Memory
    if (!idle) return ReplyTrial.Busy
    return try {
        val result = measure(model)
        currentCoroutineContext().ensureActive()
        if (result.answer.isBlank()) ReplyTrial.Failed else ReplyTrial.Output(result)
    } catch (e: CancellationException) { throw e }
    catch (_: LinkageError) { ReplyTrial.Unsupported }
    catch (_: Exception) { ReplyTrial.Failed }
}
