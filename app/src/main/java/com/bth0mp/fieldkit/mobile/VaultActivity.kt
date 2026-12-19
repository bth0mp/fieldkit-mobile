package com.bth0mp.fieldkit.mobile

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.file.Files
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun VaultSettingsLink() {
    val context = LocalContext.current
    ToolLink("Settings", "Privacy · Vault and recovery") {
        context.startActivity(Intent(context, VaultActivity::class.java))
    }
}

private const val ALIAS = "fieldkit.private.v1"

// Only keys created from Android 9 on can require an unlocked device. Existing keys keep their properties.
internal fun unlockedDeviceRequired(sdk: Int) = sdk >= 28

private fun deviceKey(root: File): SecretKey {
    if (Build.VERSION.SDK_INT < 30) throw UnsupportedOperationException("Vault requires Android 11")
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (store.containsAlias(ALIAS)) {
        return store.getKey(ALIAS, null) as? SecretKey ?: throw java.security.InvalidKeyException()
    }
    if (!Files.notExists(File(root, "records").toPath())) throw java.security.InvalidKeyException()
    val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setUserAuthenticationRequired(true)
        .setUserAuthenticationParameters(SESSION_SECONDS, KeyProperties.AUTH_DEVICE_CREDENTIAL)
        .apply { if (unlockedDeviceRequired(Build.VERSION.SDK_INT)) setUnlockedDeviceRequired(true) }
        .build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(spec); generateKey()
    }
}

private fun deleteVaultKey() {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
}

internal enum class VaultAction(val label: String) {
    Browse("Unlock vault"), FileCopy("Choose file to copy"), Export("Create portable backup"), Restore("Choose backup to restore")
}

internal class VaultRequest(val action: VaultAction, val uri: Uri? = null)

// A saved picker or credential step comes back only if its name is still known.
internal fun savedVaultAction(name: String?): VaultAction? = VaultAction.entries.firstOrNull { it.name == name }

// Only the unlock step needs no file, so only it is rebuilt after a recreation. A chosen file is never saved.
internal fun restoredUnlockAction(name: String?): VaultAction? = savedVaultAction(name)?.takeIf { it == VaultAction.Browse }

private enum class VaultRoute { Settings, Privacy, Locked }

class VaultActivity : ComponentActivity() {
    private val guard by lazy { getSystemService(KeyguardManager::class.java) }
    private var route by mutableStateOf(VaultRoute.Settings)
    private var lease by mutableStateOf<VaultLease?>(null)
    private var request by mutableStateOf<VaultRequest?>(null)
    private var message by mutableStateOf("")
    private var authenticating = false
    private var picking: VaultAction? = null
    private val supported get() = Build.VERSION.SDK_INT >= 30 && guard.isDeviceSecure

    // Lifecycle-scoped callbacks on ComponentActivity's own registry. No FragmentActivity or fragments.
    private val document = activityResultRegistry.register("vault.document", this, StartActivityForResult()) { result ->
        val action = picking ?: return@register
        picking = null
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null && uri.scheme == "content") {
            request = VaultRequest(action, uri)
            message = "Local document selected. Unlock to continue."
        } else message = "Nothing selected."
    }

    private val credential = activityResultRegistry.register("vault.credential", this, StartActivityForResult()) { result ->
        if (!authenticating) return@register
        authenticating = false
        val confirmed = result.resultCode == RESULT_OK && supported && !guard.isDeviceLocked
        // A chosen file is not kept through a recreation, so a confirmed lock can come back without one.
        if (confirmed && request != null) lease = VaultLease(SystemClock::elapsedRealtime)
        else if (confirmed) message = "Screen lock confirmed. The chosen file was not kept, so choose it again."
        else message = "Vault locked. Device credential not confirmed."
    }

    @Suppress("DEPRECATION") // System credential only, without requesting biometric access.
    private fun unlock() {
        if (!supported || authenticating || lease != null) return
        try {
            val intent = checkNotNull(guard.createConfirmDeviceCredentialIntent("Unlock Fieldkit vault", "Confirm your screen lock"))
            authenticating = true
            credential.launch(intent)
        } catch (_: Exception) {
            authenticating = false
            message = "Device credential confirmation unavailable. Vault locked."
        }
    }

    private fun choose(action: VaultAction) {
        if (action == VaultAction.Browse) {
            request = VaultRequest(action)
            unlock()
            return
        }
        val create = action == VaultAction.Export
        val intent = Intent(if (create) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
            type = if (create) "application/octet-stream" else "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            if (create) putExtra(Intent.EXTRA_TITLE, "fieldkit-backup.fkv")
        }
        picking = action
        try { document.launch(intent) } catch (_: Exception) {
            picking = null
            message = "Local picker unavailable."
        }
    }

    private fun closeVault() {
        lease?.lock()
        lease = null
        request = null
        window.decorView.visibility = View.INVISIBLE
        finish()
    }

    override fun onPause() {
        if (lease != null) closeVault()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus && lease != null) closeVault()
    }

    // Only the two pending flags and the action name. Never the file, the unlocked state or any key material.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("vault.authenticating", authenticating)
        outState.putString("vault.picking", picking?.name)
        outState.putString("vault.action", request?.action?.name)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            authenticating = it.getBoolean("vault.authenticating")
            picking = savedVaultAction(it.getString("vault.picking"))
            request = restoredUnlockAction(it.getString("vault.action"))?.let { action -> VaultRequest(action) }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.filterTouchesWhenObscured = true
        window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= 30) {
            window.decorView.importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        darkSurfaceBars()
        setContent {
            MaterialTheme(colorScheme = palette) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
                            val active = lease
                            val selection = request
                            if (active == null || selection == null) LockedSettings() else {
                                BackHandler { closeVault() }
                                LaunchedEffect(active) {
                                    while (active.live && supported && !guard.isDeviceLocked) delay(250)
                                    closeVault()
                                }
                                VaultContent(active, selection, ::closeVault) {
                                    val root = File(noBackupFilesDir, "private-v1")
                                    check(root.isDirectory || root.mkdirs())
                                    VaultDisk(root, { deviceKey(root) }, active, checkDevice = {
                                        check(supported && !guard.isDeviceLocked)
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun LockedSettings() {
        var typed by remember { mutableStateOf("") }
        var erasing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        // File deletes and the Keystore call run off the main thread. The state changes stay on it.
        fun erase() {
            if (erasing) return
            erasing = true
            val root = File(noBackupFilesDir, "private-v1")
            scope.launch {
                message = try {
                    withContext(Dispatchers.IO) { eraseVault(root) { deleteVaultKey() } }
                    typed = ""
                    "Vault erased. It starts empty the next time you use it."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) { "Vault could not be erased. Check storage and try again." }
                finally { erasing = false }
            }
        }
        fun back() {
            message = ""
            when {
                request != null -> request = null
                route == VaultRoute.Locked -> route = VaultRoute.Privacy
                route == VaultRoute.Privacy -> route = VaultRoute.Settings
                else -> finish()
            }
        }
        BackHandler { back() }
        TextButton(::back) { Text("Back") }
        key(route) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (route) {
                    VaultRoute.Settings -> {
                        Text("Settings", style = MaterialTheme.typography.headlineMedium)
                        ToolLink("Privacy", "Private copies and recovery") { route = VaultRoute.Privacy }
                    }
                    VaultRoute.Privacy -> {
                        Text("Privacy", style = MaterialTheme.typography.headlineMedium)
                        ToolLink("Vault and recovery", "Locked · Private preview") { route = VaultRoute.Locked }
                    }
                    VaultRoute.Locked -> {
                        Text("Vault and recovery", style = MaterialTheme.typography.headlineSmall)
                        Text("LOCKED · PRIVATE PREVIEW", color = Violet)
                        Text("Use disposable data only. Independent security review, key loss and clean-device restore tests are pending.")
                        Text("Copies only. Originals stay visible and searchable outside the vault. Vault copies never join search, chat, sharing or automatic backups.")
                        Text("Locks on leaving, losing focus or after two minutes, even during work. Only the current device key and screen lock open local copies. Losing that key, resetting the lock or uninstalling can lose them forever.", color = Quiet)
                        Text("Recovery needs a separate portable backup and its passphrase. Erase removes only the vault copies and key, never backups, notes or other data. Choose trusted local storage only. Creating a backup reserves a new empty file before unlock; discard it if canceled.", color = Quiet)
                        Text("Up to 48 items · 1 MiB per file · 2 MiB total. Unlock to browse or copy saved notes.")
                        if (message.isNotEmpty()) Text(message, color = Violet)
                        Text("Erase vault and start again", style = MaterialTheme.typography.titleMedium)
                        Text("Type $ERASE_WORD to remove the vault copies and their key. Backups and notes stay.", color = Quiet)
                        OutlinedTextField(typed, { typed = it.take(16) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text("Type $ERASE_WORD") })
                        Button(::erase, enabled = eraseConfirmed(typed) && !erasing) { Text("Erase vault and start again") }
                        if (!supported) Text("Requires Android 11 or later and a device PIN, pattern or password.")
                        else if (request != null) {
                            Text(request!!.action.label)
                            Button(::unlock) { Text("Confirm device credential") }
                            TextButton(::back) { Text("Cancel selection") }
                        } else VaultAction.entries.forEach { action ->
                            OutlinedButton({ choose(action) }, Modifier.fillMaxWidth()) { Text(action.label) }
                        }
                    }
                }
            }
        }
    }
}
