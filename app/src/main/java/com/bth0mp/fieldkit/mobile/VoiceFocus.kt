package com.bth0mp.fieldkit.mobile

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.*
import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

// Observe the dialog window itself, not the activity behind it.
@Composable
internal fun voiceForeground(lost: () -> Unit): () -> Boolean {
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latest by rememberUpdatedState(lost)
    DisposableEffect(view, lifecycle) {
        val windows = view.viewTreeObserver
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { if (!it) latest() }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) latest()
        }
        windows.addOnWindowFocusChangeListener(focus)
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (windows.isAlive) windows.removeOnWindowFocusChangeListener(focus)
            latest()
        }
    }
    return { view.isAttachedToWindow && view.hasWindowFocus() && lifecycle.currentState == Lifecycle.State.RESUMED }
}

// One lease from capture through the final utterance (including model initialization).
// Never resume on focus gain. Ignore queued events from a released lease.
internal class VoiceFocus(context: Context, private val interrupted: () -> Unit) {
    private val app = context.applicationContext
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var active = false
    private fun lost() { if (active) interrupted() }
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener({ if (it < 0) lost() }, main).build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { lost() }
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
            if (removed.any { it.isSink }) lost()
        }
    }

    fun acquire(): Boolean {
        val manager = audio ?: return false
        try {
            active = true
            ContextCompat.registerReceiver(app, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            manager.registerAudioDeviceCallback(devices, main)
            if (manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return true
        } catch (_: RuntimeException) { /* fail closed */ }
        release()
        return false
    }

    fun release() {
        if (!active) return
        active = false
        runCatching { app.unregisterReceiver(noisy) }
        runCatching { audio?.unregisterAudioDeviceCallback(devices) }
        runCatching { audio?.abandonAudioFocusRequest(request) }
    }
}
