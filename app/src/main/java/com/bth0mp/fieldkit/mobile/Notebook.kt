package com.bth0mp.fieldkit.mobile

const val MAX_LENGTH = 8000

fun canSave(text: String) = text.isNotBlank() && text.length <= MAX_LENGTH

fun matchingLine(text: String, query: String): Int? {
    val term = query.trim()
    if (term.isEmpty()) return null
    val index = text.lineSequence().indexOfFirst { it.contains(term, ignoreCase = true) }
    return if (index < 0) null else index + 1
}
