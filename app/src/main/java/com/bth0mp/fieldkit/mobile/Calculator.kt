package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.math.MathContext

private const val maxExpression = 96

internal data class CalculatorState(
    val expression: String = "",
    val error: String? = null,
    val answered: Boolean = false
) : java.io.Serializable {
    fun press(key: Char): CalculatorState = when (key) {
        'C' -> CalculatorState()
        '<' -> CalculatorState(expression.dropLast(1))
        '=' -> if (error != null) this else evaluate()
        else -> {
            val start = if (answered && (key.isDigit() || key == '.')) "" else expression
            if (start.length >= maxExpression) copy(error = "Expression too long. Use backspace or clear.")
            else CalculatorState(start + key)
        }
    }

    private fun evaluate(): CalculatorState {
        var cursor = 0
        fun number(): BigDecimal? {
            val start = cursor
            if (expression.getOrNull(cursor) == '-') cursor++
            while (cursor < expression.length && expression[cursor] in "0123456789.") cursor++
            return expression.substring(start, cursor).toBigDecimalOrNull()
        }

        // Only fold a term into the sum once all its products and quotients are known.
        val invalid = copy(error = "Check the numbers and operators.")
        var sum = BigDecimal.ZERO
        var term = number() ?: return invalid
        while (cursor < expression.length) {
            val operator = expression[cursor++]
            val next = number() ?: return invalid
            when (operator) {
                '+', '-' -> {
                    sum += term
                    term = if (operator == '-') -next else next
                }
                '*' -> term *= next
                '/' -> {
                    if (next.signum() == 0) return copy(error = "Cannot divide by zero.")
                    term = try { term.divide(next) } catch (_: ArithmeticException) {
                        term.divide(next, MathContext.DECIMAL128)
                    }
                }
                else -> return invalid
            }
        }
        val result = (sum + term).stripTrailingZeros().toPlainString()
        if (result.length > maxExpression) return copy(error = "Result too long to display.")
        return CalculatorState(result, answered = true)
    }
}

private fun String.symbols() = replace('*', '×').replace('/', '÷').replace('-', '−')

@Composable
internal fun CalculatorScreen() {
    var state by rememberSaveable { mutableStateOf(CalculatorState()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(color = Panel, shape = MaterialTheme.shapes.large) {
            Text(state.expression.ifEmpty { "0" }.symbols(),
                Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.End, style = MaterialTheme.typography.headlineMedium)
        }
        state.error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
        for (row in listOf("C<", "789/", "456*", "123-", "0.=+")) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (key in row) {
                    val label = when (key) {
                        'C' -> "Clear"
                        '<' -> "Backspace"
                        else -> key.toString().symbols()
                    }
                    val action = key in "+-*/="
                    Button(onClick = { state = state.press(key) }, modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                        shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(6.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (action) Violet else Panel,
                            contentColor = if (action) Ink else LocalContentColor.current)) {
                        Text(label, style = if (label.length > 1) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
    }
}
