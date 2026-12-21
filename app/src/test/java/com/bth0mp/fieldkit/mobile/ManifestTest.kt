package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

// Libraries add permissions to the installed app. The ones this app never uses are taken out again in its
// own manifest. The merged result is checked on the built APK; this test keeps the lines from being lost.
class ManifestTest {
    private val manifest = File("src/main/AndroidManifest.xml").readText()

    private fun line(permission: String) =
        manifest.lineSequence().firstOrNull { "\"android.permission.$permission\"" in it }

    @Test fun permissionsForBackgroundWorkAreRemoved() {
        for (unused in listOf("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "WAKE_LOCK", "RECEIVE_BOOT_COMPLETED")) {
            val declared = line(unused)
            assertNotNull(unused, declared)
            assertTrue(unused, "tools:node=\"remove\"" in declared!!)
        }
    }

    @Test fun permissionsTheAppUsesAreKept() {
        for (used in listOf("INTERNET", "ACCESS_NETWORK_STATE", "RECORD_AUDIO", "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION")) {
            val declared = line(used)
            assertNotNull(used, declared)
            assertFalse(used, "tools:node" in declared!!)
        }
    }

    // H1 keeps work in the visible app. A service of the app's own that runs in the foreground would need
    // the permissions above again.
    @Test fun theAppDeclaresNoForegroundService() {
        assertFalse("foregroundServiceType" in manifest)
    }
}
