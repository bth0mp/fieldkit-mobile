package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@Composable
internal fun Converter() {
    var conversion by remember { mutableStateOf(Conversion()) }
    var picker by remember { mutableStateOf<UnitPicker?>(null) }
    val separator = remember { java.text.DecimalFormatSymbols.getInstance().decimalSeparator }
    val reading = readDecimal(conversion.input, separator)
    val answer = reading?.let { conversion.from.convert(it, conversion.to) }
    val invalid = conversion.input.isNotEmpty() && answer == null && !isIncomplete(reading.orEmpty())
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${conversion.from.group} · Choose From to change category", color = Quiet)
        OutlinedButton(onClick = { picker = UnitPicker.From }, modifier = Modifier.fillMaxWidth()) {
            Text("From: ${conversion.from.label} (${conversion.from.symbol})")
        }
        OutlinedButton(onClick = { picker = UnitPicker.To }, modifier = Modifier.fillMaxWidth()) {
            Text("To: ${conversion.to.label} (${conversion.to.symbol})")
        }
        OutlinedTextField(conversion.input, { conversion = conversion.copy(input = it.take(VALUE_LIMIT + 1)) },
            Modifier.fillMaxWidth(), singleLine = true, isError = invalid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            label = { Text("Value in ${conversion.from.symbol}") },
            supportingText = {
                if (conversion.input.length > VALUE_LIMIT) Text("Too long. Replace with at most $VALUE_LIMIT characters.")
                else if (invalid) Text(if (separator == ',') "Use digits with one decimal comma or point." else "Use digits with one decimal point.")
            })
        if (answer != null) {
            understood(conversion.input, separator)?.let { Text("Read as $it ${conversion.from.symbol}", color = Quiet) }
            Text("$answer ${conversion.to.symbol}", style = MaterialTheme.typography.headlineSmall, color = Violet)
            Text("Approximate · up to 18 significant digits", color = Quiet)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { conversion = conversion.swap() }) { Text("Swap units") }
            TextButton(onClick = { conversion = conversion.copy(input = "") }) { Text("Clear") }
        }
        Text("Swapping keeps the number you entered. Leaving clears it.", color = Quiet)
    }
    picker?.let { side ->
        UnitChoices(if (side == UnitPicker.To) conversion.from else null, { picker = null }) { unit ->
            conversion = if (side == UnitPicker.From) conversion.withSource(unit) else conversion.copy(to = unit)
            picker = null
        }
    }
}

private enum class UnitPicker { From, To }

@Composable
private fun UnitChoices(source: FieldUnit?, cancel: () -> Unit, choose: (FieldUnit) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = findUnits(query, source)
    Dialog(onDismissRequest = cancel) {
        Surface(shape = MaterialTheme.shapes.large, color = Panel) {
            LazyColumn(Modifier.fillMaxWidth().imePadding().padding(16.dp)) {
                item {
                    Text(if (source == null) "Convert from" else "Convert ${source.symbol} to",
                        style = MaterialTheme.typography.titleLarge)
                }
                item {
                    OutlinedTextField(query, { query = it.take(UNIT_QUERY_LIMIT) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text("Name, category or symbol") })
                }
                item { TextButton(onClick = cancel) { Text("Cancel") } }
                if (matches.isEmpty()) item { Text("No matching units. Try a shorter search.") }
                items(matches, key = { it.name }) { unit ->
                    TextButton(onClick = { choose(unit) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("${unit.label} (${unit.symbol}) · ${unit.group}", Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
