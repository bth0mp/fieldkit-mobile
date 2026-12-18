package com.bth0mp.fieldkit.mobile

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val sensorTypes = mapOf(
    Sensor.TYPE_ACCELEROMETER to Channel.Motion,
    Sensor.TYPE_MAGNETIC_FIELD to Channel.Magnetic,
    Sensor.TYPE_PRESSURE to Channel.Air
)

private class FieldListener(private val manager: SensorManager?) : SensorEventListener {
    private val start = SystemClock.elapsedRealtime()
    private val active = sensorTypes.mapNotNull { (type, channel) ->
        try {
            val sensor = manager?.getDefaultSensor(type) ?: return@mapNotNull null
            channel.takeIf { manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL) }
        } catch (_: RuntimeException) { null }
    }.toSet()
    val session = SensorSession(start, active)

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    override fun onSensorChanged(event: SensorEvent) {
        val channel = sensorTypes[event.sensor.type] ?: return
        val v = event.values
        if (v.isEmpty() || (channel != Channel.Air && v.size < 3)) return
        session.accept(channel, SensorSample(event.timestamp / 1_000_000L, event.accuracy,
            v[0].toDouble(), v.getOrElse(1) { 0f }.toDouble(), v.getOrElse(2) { 0f }.toDouble()))
    }

    fun close() {
        session.close()
        manager?.unregisterListener(this)
    }
}

@Composable
internal fun SensorPanel() {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var readings by remember { mutableStateOf<FieldReadings?>(null) }
    var paused by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    DisposableEffect(lifecycle, view, paused) {
        var listener: FieldListener? = null
        var tick: Job? = null
        fun stop() {
            tick?.cancel()
            listener?.close()
            listener = null
            readings = null
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) stop()
            if (event == Lifecycle.Event.ON_RESUME && !paused && listener == null) {
                val source = FieldListener(view.context.getSystemService(SensorManager::class.java))
                listener = source
                tick = scope.launch {
                    while (true) {
                        readings = view.display?.let { source.session.read(SystemClock.elapsedRealtime(), it.rotation) }
                        delay(250)
                    }
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); stop() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { paused = !paused }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (paused) "Resume readings" else "Pause readings")
        }
        val panel = readings
        if (paused || panel == null) {
            Text(if (paused) "Readings paused" else "Waiting for display")
        } else {
            ReadingCard("Magnetic heading", panel.compass,
                "Point the top of the screen forward. This is not true north. To calibrate, move away from metal and magnets, then slowly trace a figure eight with the phone. Check against a known direction.")
            ReadingCard("Level", panel.level,
                "Rest face up on a steady surface. Plus means that edge is higher. Check on a known flat surface without a case; a raised camera can tilt the phone.")
            ReadingCard("Air pressure", panel.pressure, "Local pressure at the phone, not adjusted to sea level.")
        }
        Text("Accuracy comes from the device, not a guarantee. Don’t rely on this alone for navigation. No location needed. Readings stop when you leave and aren’t saved.", color = Quiet)
    }
}

@Composable
private fun ReadingCard(title: String, reading: Instrument, hint: String) {
    Surface(color = Panel, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (reading.value != null) {
                Text(reading.value, color = Violet, style = MaterialTheme.typography.headlineSmall)
                Text("Accuracy: ${reading.status}")
            } else Text(reading.status, color = Violet)
            Text(hint, color = Quiet)
        }
    }
}
