package com.bth0mp.fieldkit.mobile

val alphabet = listOf(
    "Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India",
    "Juliett", "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo",
    "Sierra", "Tango", "Uniform", "Victor", "Whiskey", "X-ray", "Yankee", "Zulu"
)

fun spell(input: String): String? {
    if (input.isBlank() || input.length > 60 || !input.matches(Regex("[A-Za-z ]+"))) return null
    return input.trim().uppercase().split(Regex(" +")).joinToString(" / ") { word ->
        word.map { alphabet[it - 'A'] }.joinToString(" ")
    }
}
