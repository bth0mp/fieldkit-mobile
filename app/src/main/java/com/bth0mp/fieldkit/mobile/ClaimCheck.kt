package com.bth0mp.fieldkit.mobile

// Literal comparison only. Never treat overlap as a vote for factual support.
private val boundary = Regex("""[\r\n]+|(?<=[.!?;])\s+""")
private val bracketNumber = Regex("""\[([0-9]+)]""")
private val literal = Regex("""[-+−]?[0-9]+(?:[.,][0-9]+)*+%?""")
private fun numbers(text: String) = literal.findAll(text).map { it.value }.toSet()

internal class AnswerPart(val text: String, private val savedNumbers: List<Set<String>>) {
    private val plain = bracketNumber.replace(text, " ")
    private val values = numbers(plain)
    private val markers = bracketNumber.findAll(text).map { it.groupValues[1] }.toSet()
    val cited = (1..savedNumbers.size).filter { "$it" in markers }.toSet()
    val badMarker = markers.size != cited.size || '[' in plain || ']' in plain
    val absent = if (cited.isEmpty()) emptySet() else values.filterTo(mutableSetOf()) { value ->
        cited.none { value in savedNumbers[it - 1] }
    }
    fun missingFrom(number: Int) = values - savedNumbers[number - 1]
}

internal class ClaimCheck(val passages: List<String>, val parts: List<AnswerPart>, val missingWords: List<String>)

internal fun Turn.claimCheck(): ClaimCheck? {
    if (question.length > 1500) return null
    if (answer.length !in 1..8000 || excerpt.length !in 1..950 || excerpt.isBlank()) return null
    // Never infer bundle boundaries from markers in imported text.
    val passages = if (sourceCount == 1 && links.isEmpty()) listOf(excerpt) else citations().map { it.saved }
    if (passages.isEmpty() || passages.any { it.isBlank() }) return null
    val savedNumbers = passages.map { numbers(bracketNumber.replace(it, " ")) }
    val parts = boundary.splitToSequence(answer).map { it.trim() }.filter { it.isNotEmpty() }
        .take(65).toList()
    if (parts.size !in 1..64) return null
    return ClaimCheck(passages, parts.map { AnswerPart(it, savedNumbers) }, missingQuestionWords(question, passages))
}
