package com.bth0mp.fieldkit.mobile

import com.bth0mp.fieldkit.mobile.UnitGroup.*
import java.math.MathContext
import java.math.RoundingMode

internal const val VALUE_LIMIT = 18
internal const val UNIT_QUERY_LIMIT = 48
private val decimal = Regex("[+-]?[0-9]*[.]?[0-9]*")

// A lone sign or point is still being typed, so it is not shown as an error.
internal fun isIncomplete(input: String) = input in setOf("-", "+", ".", "-.", "+.")
private val precision = MathContext(18, RoundingMode.HALF_UP)

// The text as read. A comma is the decimal mark only when the phone's decimal separator is a comma.
// Null for two marks, or for a comma on a phone whose separator is a point.
internal fun readDecimal(input: String, separator: Char): String? {
    val marks = input.count { it == '.' || it == ',' }
    if (marks > 1 || separator != ',' && ',' in input) return null
    return input.replace(',', '.')
}

// The value as understood, in the phone's own separator, so a misread shows next to the answer.
internal fun understood(input: String, separator: Char): String? =
    readDecimal(input, separator)?.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()?.replace('.', separator)

internal enum class UnitGroup { Length, Mass, Volume, Pressure, Temperature }

// Factors map to km, kg, L, Pa or °F. Apply the Celsius offset before dividing.
internal enum class FieldUnit(
    val group: UnitGroup, val symbol: String, val label: String, factor: String, vararg aliases: String
) {
    Kilometre(Length, "km", "Kilometres", "1", "kilometers"),
    Mile(Length, "mi", "Miles", "1.609344"),
    Metre(Length, "m", "Metres", "0.001", "meters"),
    Centimetre(Length, "cm", "Centimetres", "0.00001", "centimeters"),
    Millimetre(Length, "mm", "Millimetres", "0.000001", "millimeters"),
    Inch(Length, "in", "Inches", "0.0000254"),
    Foot(Length, "ft", "Feet", "0.0003048", "foot"),
    Yard(Length, "yd", "Yards", "0.0009144", "yds"),
    NauticalMile(Length, "nmi", "Nautical miles", "1.852"),

    Kilogram(Mass, "kg", "Kilograms", "1", "kgs"),
    Pound(Mass, "lb", "Pounds", "0.45359237", "lbs"),
    Gram(Mass, "g", "Grams", "0.001"),
    Milligram(Mass, "mg", "Milligrams", "0.000001"),
    Ounce(Mass, "oz", "Ounces", "0.028349523125"),

    Litre(Volume, "L", "Litres", "1", "liters"),
    Millilitre(Volume, "mL", "Millilitres", "0.001", "milliliters", "cc"),
    UsGallon(Volume, "US gal", "US liquid gallons", "3.785411784", "us gallons"),
    ImperialGallon(Volume, "imp gal", "Imperial gallons", "4.54609", "uk gallons"),
    UsFluidOunce(Volume, "US fl oz", "US fluid ounces", "0.0295735295625"),
    ImperialFluidOunce(Volume, "imp fl oz", "Imperial fluid ounces", "0.0284130625", "uk fl oz"),

    Kilopascal(Pressure, "kPa", "Kilopascals", "1000"),
    Psi(Pressure, "psi", "Pounds per square inch", "6894.75729316836", "lbf/in²"),
    Pascal(Pressure, "Pa", "Pascals", "1"),
    Hectopascal(Pressure, "hPa", "Hectopascals", "100", "mbar", "millibars"),
    Bar(Pressure, "bar", "Bars", "100000"),
    Atmosphere(Pressure, "atm", "Standard atmospheres", "101325"),

    Celsius(Temperature, "°C", "Celsius", "1.8", "centigrade"),
    Fahrenheit(Temperature, "°F", "Fahrenheit", "1");

    val scale = factor.toBigDecimal()
    val terms = listOf(symbol, label, group.name, *aliases)

    fun convert(input: String, target: FieldUnit): String? {
        if (group != target.group || input.length > VALUE_LIMIT || !decimal.matches(input)) return null
        val value = input.toBigDecimalOrNull() ?: return null
        val offset = (if (this == Celsius) 32 else 0) - (if (target == Celsius) 32 else 0)
        return (value * scale + offset.toBigDecimal()).divide(target.scale, precision)
            .stripTrailingZeros().toPlainString()
    }
}

internal fun findUnits(query: String, source: FieldUnit? = null): List<FieldUnit> {
    if (query.length > UNIT_QUERY_LIMIT) return emptyList()
    val term = query.trim()
    return FieldUnit.entries.filter { unit ->
        (source == null || unit.group == source.group && unit != source) &&
            unit.terms.any { it.contains(term, ignoreCase = true) }
    }.sortedByDescending { unit -> unit.terms.any { it.equals(term, ignoreCase = true) } }
}

internal data class Conversion(
    val from: FieldUnit = FieldUnit.Mile,
    val to: FieldUnit = FieldUnit.Kilometre,
    val input: String = ""
) {
    val answer get() = from.convert(input, to)
    fun swap() = copy(from = to, to = from)
    fun withSource(unit: FieldUnit) = when {
        unit == to -> swap()
        unit.group == to.group -> copy(from = unit)
        else -> copy(from = unit, to = findUnits("", unit).first())
    }
}
