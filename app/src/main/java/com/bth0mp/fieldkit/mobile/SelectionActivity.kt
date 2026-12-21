package com.bth0mp.fieldkit.mobile

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*

// The review and its suggestion survive a rotation. No existing ViewModel belongs to this screen,
// so this small one holds them and is cleared when the screen finishes.
internal class SelectionHold : ViewModel() {
    var opened = false
    var review: SelectionReview? = null
    var preview by mutableStateOf<WritingEdit?>(null)

    // The selected text and the suggestion are dropped with the holder, not left to the garbage collector.
    internal fun release() { review = null; preview = null }

    override fun onCleared() = release()
}

// A restored screen is kept only when its holder survived, which is the case after a rotation.
internal fun keepsSelection(restored: Boolean, held: Boolean) = !restored || held

// A stop ends the review, except a stop that is part of a rotation.
internal fun endsOnStop(finishing: Boolean, changingConfigurations: Boolean) = !finishing && !changingConfigurations

class SelectionActivity : ComponentActivity() {
    private var task: Job? = null
    private val hold by viewModels<SelectionHold>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val kept = keepsSelection(restored = savedInstanceState != null, held = hold.opened)
        hold.opened = true
        if (!kept || intent.action != Intent.ACTION_PROCESS_TEXT || intent.type != "text/plain") {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.filterTouchesWhenObscured = true
        darkSurfaceBars()
        val caller = callingPackage
        val review = hold.review ?: try {
            SelectionReview.open(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT),
                intent.getBooleanExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true), caller)
        } catch (_: RuntimeException) { null }
        hold.review = review
        setContent {
            MaterialTheme(colorScheme = palette) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Fieldkit writing", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if (review == null) Text("Select up to $WRITING_LIMIT characters of plain text without hidden controls.",
                            Modifier.weight(1f).verticalScroll(rememberScrollState()))
                        else Review(review, caller)
                        OutlinedButton({ finish() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Cancel") }
                    }
                }
            }
        }
    }

    override fun onPause() {
        task?.cancel()
        super.onPause()
    }

    // A rotation also stops the window. Only a stop that is not a rotation ends the review.
    override fun onStop() {
        if (endsOnStop(isFinishing, isChangingConfigurations)) finish()
        super.onStop()
    }

    private fun active() = !isFinishing && lifecycle.currentState == Lifecycle.State.RESUMED

    @Composable
    private fun ColumnScope.Review(review: SelectionReview, caller: String?) {
        val root = noBackupFilesDir
        val models = remember { catalog.filter { it.isGgufChat() && it.location(root).length() == it.size }.sortedBy { it.size } }
        var selected by remember { mutableStateOf(models.firstOrNull()) }
        var busy by remember { mutableStateOf(false) }
        // A suggestion is cancelled when this screen is paused, so the screen timeout must not end it.
        KeepScreenOn(busy)
        var preview by hold::preview
        var failure by remember { mutableStateOf<String?>(null) }
        val model = selected
        val edit = preview
        fun policy(): WritingPolicy {
            val saved = getSharedPreferences("chat", MODE_PRIVATE).getString("battery", null)
            val mode = BatteryMode.entries.find { it.name == saved } ?: BatteryMode.Off
            return WritingPolicy(mode, getSystemService(PowerManager::class.java).isPowerSaveMode)
        }
        var shown by remember { mutableStateOf(policy()) }
        fun start(action: WritingAction) {
            if (model == null || !active() || task != null || preview != null || !selectionGate.available) return
            val current = policy()
            if (current != shown) {
                shown = current
                failure = writingFailure(PowerChanged())
                return
            }
            busy = true
            failure = null
            task = lifecycleScope.launch(start = CoroutineStart.LAZY) {
                try {
                    val suggestion = selectionGate.runExclusive {
                        withContext(Dispatchers.Default) {
                            val fit = application.capacity().fit(model, installed = true)
                            check(model.canMeasure(model.location(root).length() == model.size, fit)) { "Unavailable" }
                            model.writeNote(root, review.request, action, current.limited)
                        }
                    }
                    ensureActive()
                    check(review.canPreview(suggestion))
                    if (active()) preview = suggestion
                } catch (e: CancellationException) { throw e }
                catch (_: LinkageError) { failure = "Local engine unavailable." }
                catch (_: OutOfMemoryError) { failure = "Not enough memory. Try a smaller model." }
                catch (e: Exception) { failure = writingFailure(e) }
                finally { busy = false; task = null }
            }
            task?.start()
        }
        val button = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        Column(Modifier.weight(1f).verticalScroll(key(busy, edit) { rememberScrollState() }),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (review.writable) "From $caller" else "Read only · preview only", color = Quiet)
            Text("Original", color = Violet)
            Text(review.request.original)
            when {
                model == null -> Text("First install a GGUF chat model in Fieldkit → Models → Text, then select the text again.")
                busy -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Writing on this phone with ${model.name}… Cancel to stop.")
                }
                edit != null -> {
                    Text("Suggestion · ${model.name}", color = Violet)
                    Text(edit.replacement)
                    Text("Check for changed facts and missing details.")
                    if (review.writable) {
                        Text("Returning sends this plain text to $caller. It may replace the selection immediately, save it or upload it.")
                        Button({
                            if (active() && preview === edit && caller == callingPackage) {
                                review.result(edit)?.let { text ->
                                    setResult(RESULT_OK, Intent().putExtra(Intent.EXTRA_PROCESS_TEXT, text))
                                    finish()
                                }
                            }
                        }, button) { Text("Return suggestion") }
                    }
                    OutlinedButton({ preview = null }, button) { Text("Try again") }
                }
                else -> {
                    Text("On this phone only · not saved to notes or chats", color = Quiet)
                    failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text(model.name)
                    if (models.size > 1) OutlinedButton({ selected = models[(models.indexOf(model) + 1) % models.size] }, button) {
                        Text("Next model")
                    }
                    if (!selectionGate.available) Text("Wait for other model work to finish.")
                    Text(shown.label, color = Quiet)
                    WritingAction.entries.forEach { action ->
                        OutlinedButton({ start(action) }, button, enabled = selectionGate.available) { Text(action.label) }
                    }
                }
            }
        }
    }
}
