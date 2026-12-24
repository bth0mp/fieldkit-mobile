package com.bth0mp.fieldkit.mobile

// Literal comparison only. Never treat overlap as a vote for factual support.
private val boundary = Regex("""[\r\n]+|(?<=[.!?;])\s+""")
private val bracketNumber = Regex("""\[([0-9]+)]""")
private val literal = Regex("""[-+−]?[0-9]+(?:[.,][0-9]+)*+%?""")

// Mask markers without moving UTF-16 offsets in the original passage.
private fun numbers(text: String): Map<String, List<IntRange>> {
    val masked = bracketNumber.replace(text) { " ".repeat(it.value.length) }
    return literal.findAll(masked).groupBy({ it.value }, { it.range })
}

internal class NumberMatch(val value: String, val locations: Map<Int, List<IntRange>>)

internal class AnswerPart(val text: String, private val savedNumbers: List<Map<String, List<IntRange>>>,
                          passages: List<String> = emptyList()) {
    private val plain = bracketNumber.replace(text, " ")
    private val values = literal.findAll(plain).map { it.value }.toSet()
    private val markers = bracketNumber.findAll(text).map { it.groupValues[1] }.toSet()
    val cited = (1..savedNumbers.size).filter { "$it" in markers }.toSet()
    val badMarker = markers.size != cited.size || '[' in plain || ']' in plain
    val absent = if (cited.isEmpty()) emptySet() else values.filterTo(mutableSetOf()) { value ->
        cited.none { value in savedNumbers[it - 1] }
    }
    val matches = values.mapNotNull { value ->
        val found = cited.mapNotNull { number -> savedNumbers[number - 1][value]?.let { number to it } }
        if (found.isEmpty()) null else NumberMatch(value, found.toMap())
    }.sortedBy { it.locations.size == cited.size }
    val hasPartial = matches.any { it.locations.size < cited.size }
    // Where to look when the model gave no number. Shared wording is not proof either.
    val sameWording = if (markers.isNotEmpty()) emptySet() else passages.indices.filter { sameWording(plain, passages[it]) }
        .map { it + 1 }.toSet()
    fun missingFrom(number: Int) = values - savedNumbers[number - 1].keys
}

internal class ClaimCheck(val passages: List<String>, val parts: List<AnswerPart>, val missingWords: List<String>)

internal fun Turn.claimCheck(): ClaimCheck? {
    if (question.length > 1500) return null
    if (answer.length !in 1..8000 || excerpt.length !in 1..950 || excerpt.isBlank()) return null
    // Never infer bundle boundaries from markers in imported text.
    val passages = if (sourceCount == 1 && links.isEmpty()) listOf(excerpt) else citations().map { it.saved }
    if (passages.isEmpty() || passages.any { it.isBlank() }) return null
    val savedNumbers = passages.map(::numbers)
    val parts = boundary.splitToSequence(answer).map { it.trim() }.filter { it.isNotEmpty() }
        .take(65).toList()
    if (parts.size !in 1..64) return null
    return ClaimCheck(passages, parts.map { AnswerPart(it, savedNumbers, passages) }, missingQuestionWords(question, passages))
}
