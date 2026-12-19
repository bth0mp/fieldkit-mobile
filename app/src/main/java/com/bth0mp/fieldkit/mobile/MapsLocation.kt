package com.bth0mp.fieldkit.mobile

import android.Manifest.permission.*
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.math.abs

internal fun mapTimestamp(ms: Long): String = DateFormat.getDateTimeInstance().format(Date(ms))

private fun Location.recent(): Boolean = hasAccuracy() && accuracy.isFinite() && accuracy >= 0 &&
    freshMapFix(elapsedRealtimeNanos / 1_000_000, SystemClock.elapsedRealtime()) &&
    time > 0 && abs(System.currentTimeMillis() - time) <= 30_000 &&
    latitude in -90.0..90.0 && longitude in -180.0..180.0

private fun Location.pointText() = String.format(Locale.US, "%.7f,%.7f", latitude, longitude)

@Composable
internal fun MapsLocation(enabled: Boolean, canSave: Boolean, save: (String, Long, Float) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var requested by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    var status by remember { mutableStateOf("") }
    var sample by remember { mutableStateOf<Location?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[ACCESS_COARSE_LOCATION] == true || result[ACCESS_FINE_LOCATION] == true) requested = true
        else status = "Permission denied. Use manual coordinates."
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed = true
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                resumed = false
                if (requested) status = "Location stopped. Tap again or enter manually."
                requested = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (requested && resumed) {
        DisposableEffect(context, lifecycle) {
            val manager = context.getSystemService(LocationManager::class.java)
            val provider = LocationManager.GPS_PROVIDER
            var active = true
            fun failed() {
                requested = false
                status = "GPS unavailable. Use manual coordinates."
            }
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (!active || !requested || !resumed) return
                    if (!location.recent()) {
                        status = "Stale or incomplete reading ignored. Waiting for GPS…"
                        return
                    }
                    sample = Location(location)
                    requested = false
                    status = ""
                }
                override fun onProviderDisabled(provider: String) { if (active) failed() }
                override fun onProviderEnabled(provider: String) = Unit
                @Deprecated("Legacy callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            fun stop() {
                active = false
                runCatching { manager?.removeUpdates(listener) }
            }
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) stop() }
            lifecycle.addObserver(observer)
            try {
                if (manager == null || !manager.isProviderEnabled(provider) ||
                    context.checkSelfPermission(ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) failed()
                else manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            } catch (_: RuntimeException) { failed() }
            onDispose { lifecycle.removeObserver(observer); stop() }
        }
        LaunchedEffect(Unit) {
            delay(30_000)
            if (requested) { requested = false; status = "No fresh GPS reading. Enter manually." }
        }
    }
    OutlinedButton(enabled = enabled || requested, onClick = {
        if (requested) { requested = false; status = "Stopped" }
        else {
            sample = null
            status = "Waiting for GPS…"
            if (context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) requested = true
            else try { permission.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)) }
            catch (_: RuntimeException) { status = "Cannot request location. Use manual coordinates." }
        }
    }) { Text(if (requested) "Cancel GPS" else "Get one GPS reading") }
    if (status.isNotEmpty()) Text(status)
    sample?.let { fix ->
        var fresh by remember(fix) { mutableStateOf(fix.recent()) }
        LaunchedEffect(fix) { while (fresh) { delay(500); fresh = fix.recent() } }
        Text("${if (fresh) "Snapshot" else "Stale snapshot"} · not live\n${fix.pointText()} · ±${fix.accuracy} m\n${mapTimestamp(fix.time)}")
        Button(enabled = enabled && canSave && fresh, onClick = {
            if (fix.recent()) save(fix.pointText(), fix.time, fix.accuracy) else fresh = false
        }) { Text("Save GPS snapshot with name") }
        TextButton(onClick = { sample = null }) { Text("Dismiss snapshot") }
    }
}
