package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun DistancePanel() {
    var input by remember { mutableStateOf(DistanceInput()) }
    val result = input.measure()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Enter latitude, longitude in decimal degrees. Use minus for south or west. Example: 45.2, -122.6")
        CoordinateEntry("Start", input.start) { input = input.copy(start = it) }
        CoordinateEntry("Destination", input.end) { input = input.copy(end = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { input = input.reverse() }) { Text("Swap points") }
            TextButton(onClick = { input = DistanceInput() }) { Text("Clear") }
        }
        if (result != null) {
            Text(result.distanceLabel, style = MaterialTheme.typography.headlineSmall, color = Violet)
            Text("Initial bearing: ${result.bearingLabel}", style = MaterialTheme.typography.titleMedium)
        }
        Text("Approximate shortest distance on a sphere, not a trail route. Bearing starts clockwise from true north, not the magnetic north shown by the compass. Direction can change along the way.", color = Quiet)
        Text("No GPS needed. Leaving this tool clears the points.", color = Quiet)
    }
}

@Composable
private fun CoordinateEntry(label: String, text: String, change: (String) -> Unit) {
    val invalid = text.isNotEmpty() && !validPoint(text)
    OutlinedTextField(text, { change(it.take(POINT_LIMIT + 1)) }, Modifier.fillMaxWidth(),
        label = { Text("$label · latitude, longitude") }, singleLine = true, isError = invalid,
        supportingText = {
            if (text.length > POINT_LIMIT) Text("Too long. Replace with at most $POINT_LIMIT characters.")
            else if (invalid) Text("Use −90 to 90, then −180 to 180. Use a decimal point and separate values with a comma.")
        })
}
