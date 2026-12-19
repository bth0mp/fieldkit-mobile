package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

internal data class Appearance(val reduced: Boolean, val large: Boolean, val formatted: Boolean) {
    companion object {
        fun load(prefs: Map<String, *>) = Appearance(prefs["reduceFire"] == true,
            prefs["largeChat"] == true, prefs["formatChat"] != false)
    }
}

@Composable
internal fun chatBodyStyle(large: Boolean) = if (large)
    MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 30.sp)
else MaterialTheme.typography.bodyLarge

@Composable
private fun Option(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun AppearanceSettings(vm: ChatModel, close: () -> Unit) {
    val value = vm.appearance
    AlertDialog(onDismissRequest = close, containerColor = Panel, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Appearance and battery", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text("Changes are saved on this phone.", color = Quiet)
            Option("Reduce motion · still fire", value.reduced) { vm.applyAppearance(value.copy(reduced = it)) }
            Option("Larger chat text", value.large) { vm.applyAppearance(value.copy(large = it)) }
            Option("Format replies", value.formatted) { vm.applyAppearance(value.copy(formatted = it)) }
            Text(if (value.formatted) responseText("**Preview** · Read offline.") else androidx.compose.ui.text.AnnotatedString("**Preview** · Read offline."),
                style = chatBodyStyle(value.large))
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Battery mode", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            Text("Auto follows Android Battery Saver. When active, the fire stays still and chats use shorter replies and less memory. Android’s Remove animations also stops the fire.", color = Quiet)
            if (vm.busy) Text("Finish the reply before changing battery mode.", color = Violet)
            Column(Modifier.selectableGroup()) {
                BatteryMode.entries.forEach { mode ->
                    val active = vm.options.battery == mode
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(active, enabled = !vm.busy,
                        role = Role.RadioButton) { vm.setBatteryMode(mode) },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(active, null, enabled = !vm.busy)
                        Text(mode.name, Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Done") } })
}
