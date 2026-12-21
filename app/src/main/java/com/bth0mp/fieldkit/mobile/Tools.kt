package com.bth0mp.fieldkit.mobile

val alphabet = listOf(
    "Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India",
    "Juliett", "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo",
    "Sierra", "Tango", "Uniform", "Victor", "Whiskey", "X-ray", "Yankee", "Zulu"
)

// The radio word for 9 is "Niner", as in aviation and military radio.
private val digits = listOf("Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Niner")

fun spell(input: String): String? {
    if (input.isBlank() || input.length > 60 || !input.matches(Regex("[A-Za-z0-9 ]+"))) return null
    return input.trim().uppercase().split(Regex(" +")).joinToString(" / ") { word ->
        word.map { if (it.isDigit()) digits[it - '0'] else alphabet[it - 'A'] }.joinToString(" ")
    }
}
