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

internal const val GPS_WAIT_MS = 90_000L

internal fun mapTimestamp(ms: Long): String = DateFormat.getDateTimeInstance().format(Date(ms))

// Freshness uses the monotonic clock only. The GPS time and the phone's wall clock are never compared,
// so a phone whose clock is wrong or was set by hand still gets a usable reading.
internal fun readingUsable(accuracy: Float, fixMs: Long, nowMs: Long, latitude: Double, longitude: Double) =
    accuracy.isFinite() && accuracy >= 0 && freshMapFix(fixMs, nowMs) &&
        latitude in -90.0..90.0 && longitude in -180.0..180.0

// Whole seconds left in the wait, rounded up and never below zero.
internal fun gpsSecondsLeft(startMs: Long, nowMs: Long): Int =
    (((startMs + GPS_WAIT_MS - nowMs).coerceAtLeast(0L) + 999L) / 1000L).toInt()

// A coarse position is shown with fewer decimals, and is not called a snapshot.
internal fun coordinateText(latitude: Double, longitude: Double, approximate: Boolean): String =
    String.format(Locale.US, if (approximate) "%.3f,%.3f" else "%.7f,%.7f", latitude, longitude)

internal fun positionTitle(approximate: Boolean) = if (approximate) "Approximate position" else "Snapshot · not live"

internal fun saveLabel(approximate: Boolean) =
    if (approximate) "Save approximate position with name" else "Save GPS snapshot with name"

private fun Location.usable(): Boolean = hasAccuracy() && time > 0 &&
    readingUsable(accuracy, elapsedRealtimeNanos / 1_000_000, SystemClock.elapsedRealtime(), latitude, longitude)

internal class GpsReading {
    var requested by mutableStateOf(false)
    var status by mutableStateOf("")
    var left by mutableIntStateOf(0)
    var sample by mutableStateOf<Location?>(null)
    var approximate by mutableStateOf(false)
    var ask: () -> Unit = {}
}

// Call this outside the scrolling list: a list item is forgotten once it scrolls off, and the wait and the
// reading would go with it.
@Composable
internal fun rememberGpsReading(): GpsReading = remember { GpsReading() }.apply {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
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
                    if (!location.usable()) {
                        status = "Stale or incomplete reading ignored. Waiting for GPS…"
                        return
                    }
                    approximate = context.checkSelfPermission(ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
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
            val start = SystemClock.elapsedRealtime()
            while (requested) {
                left = gpsSecondsLeft(start, SystemClock.elapsedRealtime())
                if (left == 0) {
                    requested = false
                    status = "No fresh GPS reading. Enter manually."
                } else delay(1000)
            }
        }
    }
    ask = {
        sample = null
        status = "Waiting for GPS…"
        if (context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) requested = true
        else try { permission.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)) }
        catch (_: RuntimeException) { status = "Cannot request location. Use manual coordinates." }
    }
}

@Composable
internal fun MapsLocation(gps: GpsReading, enabled: Boolean, canSave: Boolean,
                          save: (String, Long, Float, Boolean) -> Unit) {
    with(gps) {
        OutlinedButton(enabled = enabled || requested, onClick = {
            if (requested) { requested = false; status = "Stopped" } else ask()
        }) { Text(if (requested) "Cancel GPS" else "Get one GPS reading") }
        if (requested && left > 0) Text("$left s left")
        if (status.isNotEmpty()) Text(status)
        sample?.let { fix ->
            Text("${positionTitle(approximate)}\n${coordinateText(fix.latitude, fix.longitude, approximate)} · ±${fix.accuracy} m\n${mapTimestamp(fix.time)}")
            Button(enabled = enabled && canSave, onClick = {
                save(coordinateText(fix.latitude, fix.longitude, approximate), fix.time, fix.accuracy, approximate)
            }) { Text(saveLabel(approximate)) }
            TextButton(onClick = { sample = null }) { Text("Dismiss snapshot") }
        }
    }
}
