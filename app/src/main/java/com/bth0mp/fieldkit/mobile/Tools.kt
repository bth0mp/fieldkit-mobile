package com.bth0mp.fieldkit.mobile

import java.math.BigDecimal
import java.math.RoundingMode

enum class Pairing(val from: String, val to: String, val factor: String) {
    Miles("mi", "km", "1.609344"),
    Pounds("lb", "kg", "0.45359237"),
    Degrees("°C", "°F", "1.8");

    fun convert(input: String, reverse: Boolean): String? {
        if (input.length > 18 || !input.matches(Regex("[+-]?[0-9]*[.]?[0-9]*"))) return null
        val value = input.toBigDecimalOrNull() ?: return null
        val ratio = BigDecimal(factor)
        val offset = if (this == Degrees) BigDecimal(32) else BigDecimal.ZERO
        val converted = if (reverse) (value - offset).divide(ratio, 6, RoundingMode.HALF_UP)
            else value * ratio + offset
        return converted.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }
}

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
