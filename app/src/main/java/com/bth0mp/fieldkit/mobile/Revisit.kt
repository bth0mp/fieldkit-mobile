package com.bth0mp.fieldkit.mobile

internal data class Revisit(val branch: ThreadLog, val question: String, val source: Passage?)

internal fun ThreadLog.revisit(index: Int): Revisit {
    require(!temporary)
    val old = turns[index]
    require(!old.passagesOnly)
    return Revisit(ThreadLog(turns = turns.take(index), project = project), old.question,
        if (old.excerpt.isEmpty()) null else Passage(old.reference, old.excerpt, old.sourceCount, old.links, old.partialSearch))
}