package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.core.content.edit
import android.net.ConnectivityManager
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.lifecycle.*
import com.google.ai.edge.litertlm.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Turn(val question: String, val answer: String, val model: String, val reference: String = "",
    val excerpt: String = "", val details: String = "", val sourceCount: Int = 1, val links: List<SourceLink> = emptyList(),
    val partial: Boolean = false, val evidenceScope: String = "", val partialSearch: Boolean = false,
    val passagesOnly: Boolean = false)
data class ThreadLog(val id: String = UUID.randomUUID().toString(), val turns: List<Turn> = emptyList(),
    val title: String = "", val pinned: Boolean = false, val project: String = "", val temporary: Boolean = false)
data class Passage(val title: String, val body: String, val sourceCount: Int = 1, val links: List<SourceLink> = emptyList(),
    val partialSearch: Boolean = false, val suggestionOnly: Boolean = false,
    // From a contents page or list of figures: it names the subject and explains nothing.
    val contents: Boolean = false)

class ChatModel(app: Application) : AndroidViewModel(app) {
    private val root = app.noBackupFilesDir
    private val liteRtCache = app.cacheDir
    private val prefs = app.getSharedPreferences("chat", 0)
    private val ruleStore = app.getSharedPreferences("project-instructions", 0)
    internal var rules by mutableStateOf(ProjectRules(ruleStore.all))
        private set

    internal fun setInstruction(project: String, text: String) {
        if (busy || organizing || text.length > PROJECT_LIMIT || project !in rules.choices(history.projects())) return
        val updated = rules.edit(project, text)
        ruleStore.edit { putString(project, updated.entries[project]) }
        rules = updated
    }
    var capacity by mutableStateOf(app.capacity())
        private set
    fun refresh() { capacity = getApplication<Application>().capacity() }
    internal var measuring by mutableStateOf(false)
        private set
    internal val measurements = mutableStateMapOf<String, List<PhoneResult>>()
    private var writing by mutableStateOf(false)
    private val local get() = LocalWork(busy, rendering, dictating, measuring, answeringPhoto, writing, downloading != null)
    private val localIdle = { local.engineFree }
    // The engine is free for a reply, dictation, a photo question, an image or writing help.
    internal val engineIdle get() = !selectionGate.running && localIdle()
    // Also no download or import: for starting a transfer, removing a model and the speed test.
    internal val transferIdle get() = engineIdle && downloading == null
    // True while this app works on something the user is waiting for. The screen stays on meanwhile. A reply
    // that waits in a dialog for the user's choice (stopped, or not saved) is not work.
    internal val working get() = local.withoutWaitingReply(replyWaits).any
    private val replyWaits get() = !canStop && !savingReply && (stopped != null || unsaved != null)
    // Why Send is off although a message is ready, when nothing else on screen says so.
    internal val sendWait get() = local.wait ?: "Writing help is running in another window.".takeIf { selectionGate.running }

    internal suspend fun suggestNote(model: LocalModel, request: WritingRequest, action: WritingAction,
                                     shown: WritingPolicy): WritingEdit {
        refresh()
        check(engineIdle && model.canMeasure(present(model), fit(model)))
        saver = power.isPowerSaveMode
        val current = WritingPolicy(options.battery, saver)
        if (shown != current) throw PowerChanged()
        val limited = current.limited
        writing = true
        try {
            val result = withContext(Dispatchers.Default) { model.writeNote(root, request, action, limited) }
            currentCoroutineContext().ensureActive()
            success(model)
            return result
        } finally {
            writing = false
            refresh()
        }
    }

    // Kit turns live only in the kit sheet. Never borrow the active chat, instructions or draft.
    internal suspend fun kitReply(kit: FieldKit, evidence: Passage, previous: Turn?, question: String): Turn {
        val model = checkNotNull(kit.model)
        refresh()
        check(engineIdle && model.canMeasure(present(model), fit(model)))
        val limited = options.battery.active(power.isPowerSaveMode)
        measuring = true
        try {
            return withContext(Dispatchers.Default) { kit.answer(root, evidence, previous, question, limited) }
        } finally { measuring = false; refresh() }
    }

    internal suspend fun measure(model: LocalModel): PhoneResult = measure(model, false)

    internal suspend fun measure(model: LocalModel, compare: Boolean): PhoneResult {
        check(transferIdle)
        // The test starts from nothing: no model of ours is in memory while it runs, or when the fit is judged.
        releaseKeptFor(present(model) && model.isGgufChat(), { keptReply.release(); refresh() }) {
            model.canMeasure(present(model), fit(model))
        }
        val mode = options.battery
        fun powerState(): String {
            val saving = power.isPowerSaveMode
            return "Battery $mode · Saver ${if (saving) "on" else "off"} · limits ${if (mode.active(saving)) "active" else "off"}"
        }
        measuring = true
        try {
            val result = withContext(Dispatchers.Default) {
                if (!compare) listOf(model.phoneCheck(root, powerState()))
                else model.compareRuns(root, ::powerState) {
                    val phone = getApplication<Application>().capacity()
                    !phone.low && (NativeCpu.retained() || phone.canCompare(model))
                }
            }
            currentCoroutineContext().ensureActive()
            measurements[model.key] = result
            success(model)
            return result.first()
        } finally {
            measuring = false
            refresh()
        }
    }

    private var answeringPhoto by mutableStateOf(false)
    private var visionParts by mutableStateOf(visionFiles.filter { it.location(root).length() == it.size }.toSet())
    internal val photoFit get() = capacity.visionFit(savedHashes, visionFiles.all { it.sha in ran })

    internal suspend fun askPhoto(photo: android.graphics.Bitmap, question: String): String {
        check(engineIdle)
        releaseKeptFor(visionReady(savedHashes), { keptReply.release(); refresh() }) { photoFit.allowed }
        answeringPhoto = true
        try {
            val result = withContext(Dispatchers.Default) {
                describePhoto(root, photo.rgb(), photo.width, photo.height, question).photoAnswer()
            }
            currentCoroutineContext().ensureActive()
            visionFiles.forEach(::success)
            return result
        } finally {
            answeringPhoto = false
            refresh()
        }
    }

    internal var dictating by mutableStateOf(false)
    internal var voiceReady by mutableStateOf(voiceModel.location(root).length() == voiceModel.size)
        private set
    var pictureReady by mutableStateOf(pictureModel.location(root).length() == pictureModel.size)
        private set
    internal var imageRender by mutableStateOf<ImageRender?>(null)
        private set
    val rendering get() = imageRender != null
    internal var imageStyle by mutableStateOf(ImageStyle.Plain)
    var description by mutableStateOf("")
    var bitmap by mutableStateOf<android.graphics.Bitmap?>(null)
        private set
    private var ran by mutableStateOf(prefs.getStringSet("ran", emptySet()).orEmpty().toSet())
    private fun success(model: LocalModel) {
        ran = ran + model.sha
        prefs.edit().putStringSet("ran", ran).apply()
    }
    fun present(model: LocalModel) = when (model) {
        in visionFiles -> model in visionParts
        voiceModel -> voiceReady
        pictureModel -> pictureReady
        else -> installed.any { it.sha == model.sha }
    }

    // Off: dictation expects the phone's language, which is faster. On: the speech model detects it.
    internal var detectSpeech by mutableStateOf(prefs.getBoolean("detectSpeech", false))
        private set
    internal fun detectSpeech(on: Boolean) {
        detectSpeech = on
        prefs.edit().putBoolean("detectSpeech", on).apply()
    }

    internal suspend fun transcribe(pcm: ShortArray): String {
        check(dictating && voiceReady && audible(pcm) && canRun(voiceModel))
        val language = dictationLanguage(detectSpeech, java.util.Locale.getDefault().language)
        val text = withContext(Dispatchers.Default) {
            check(checkModelOnce(root, voiceModel) { ensureActive() } == ModelCheck.Verified)
            ensureActive()
            val decoding = coroutineContext.job
            val bytes = NativeCpu.transcribe(voiceModel.location(root).absolutePath, pcm, language) { !decoding.isActive }
            ensureActive()
            bytes.decodeToString().trim()
        }
        if (text.isNotEmpty()) success(voiceModel)
        return text
    }
    fun fit(model: LocalModel) = capacity.fit(model, present(model), model.sha in ran)
    private fun canRun(model: LocalModel): Boolean {
        refresh()
        val fit = fit(model)
        if (!fit.allowed) error = fit.status
        return fit.allowed
    }
    private val gallery = Gallery(root)
    internal var kept by mutableStateOf<List<Gallery.Entry>>(emptyList())
        private set
    internal var imageWorking by mutableStateOf(true)
        private set
    internal var keptLatest by mutableStateOf<Gallery.Entry?>(null)
        private set
    private val exports = GalleryExport<android.graphics.Bitmap>()

    internal fun createPicture(expected: String) {
        if (!engineIdle || imageWorking || !pictureReady) return
        keptReply.release()
        refresh()
        val render = ImageRender.start(imageStyle, description, expected, fit(pictureModel)) ?: return
        imageRender = render
        viewModelScope.launch {
            try {
                val result = render.run(draw = { prompt ->
                    withContext(Dispatchers.Default) { Picture.generate(pictureModel.location(root), prompt) }
                }, save = { image ->
                    withContext(Dispatchers.IO) { gallery.saveLatest(image::writePng) }
                }) ?: return@launch
                bitmap = result
                keptLatest = null
                success(pictureModel)
            } catch (e: CancellationException) { throw e }
            catch (_: LinkageError) { error = "The image engine isn’t available on this device." }
            catch (_: Exception) { error = "Couldn’t finish or save the image. Check storage and memory." }
            finally { imageRender = null; refresh() }
        }
    }
    private fun imageAction(failure: String, action: suspend () -> Unit) {
        if (imageWorking || rendering) return
        imageWorking = true
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Gallery.Full) { error = "Gallery full. Remove a kept image first." }
            catch (_: Exception) { error = failure }
            finally { imageWorking = false; refresh() }
        }
    }

    internal fun keepLatest(image: android.graphics.Bitmap) {
        if (bitmap !== image || keptLatest != null) return
        imageAction("Couldn’t keep this image. Check available storage.") {
            val entry = withContext(Dispatchers.IO) { gallery.keep(image::writePng) }
            keptLatest = entry
            kept = listOf(entry) + kept
        }
    }

    internal fun removeKept(entry: Gallery.Entry) {
        if (entry !in kept) return
        imageAction("Couldn’t remove this image.") {
            withContext(Dispatchers.IO) { gallery.remove(entry) }
            kept = kept - entry
            if (keptLatest == entry) keptLatest = null
        }
    }

    // Scrolling quickly should not allocate a full set of compressed buffers at once.
    private val previewIO = Dispatchers.IO.limitedParallelism(1)
    internal suspend fun preview(entry: Gallery.Entry, sample: Int) = withContext(previewIO) {
        val bytes = gallery.read(entry)
        GalleryPreview(GallerySource(entry, bytes), decodeGalleryImage(bytes, sample))
    }

    internal suspend fun loadPhoto(uri: android.net.Uri) = withContext(previewIO) {
        getApplication<Application>().preview(uri)
    }

    internal suspend fun editPreview(original: android.graphics.Bitmap, anchor: PhotoAnchor, effect: GalleryEffect?) = withContext(previewIO) {
        val (x, y, side) = anchor.square(original.width, original.height)
        val square = android.graphics.Bitmap.createBitmap(original, x, y, side, side)
        val image = square.scale(384, 384, filter = true)
        if (effect == null) return@withContext image
        val pixels = IntArray(384 * 384)
        image.getPixels(pixels, 0, 384, 0, 0, 384, 384)
        android.graphics.Bitmap.createBitmap(effect.applyTo(pixels), 384, 384, android.graphics.Bitmap.Config.ARGB_8888)
    }

    internal fun keepPhoto(image: android.graphics.Bitmap) {
        imageAction("Couldn’t keep the photo copy. Check available storage.") {
            val entry = withContext(Dispatchers.IO) { gallery.keep(image::writePng) }
            kept = listOf(entry) + kept
        }
    }

    internal fun keepEdit(edit: GalleryPreview) {
        if (edit.source.entry !in kept) {
            error = "Original no longer available."
            return
        }
        imageAction("Couldn’t save the edit. Check storage and reopen the original.") {
            val entry = withContext(Dispatchers.IO) { gallery.keepEdit(edit.source, edit.image::writePng) }
            kept = listOf(entry) + kept
        }
    }

    internal fun beginExport(image: android.graphics.Bitmap) = exports.begin(image)

    internal fun export(token: String?, uri: android.net.Uri?) {
        val image = exports.take(token)
        if (uri == null) return
        if (image == null || imageWorking || rendering) {
            error = "Couldn’t save a copy. Select the image again."
            return
        }
        imageAction("Couldn’t save a copy. Choose a writable destination.") {
            withContext(Dispatchers.IO) {
                checkNotNull(getApplication<Application>().contentResolver.openOutputStream(uri, "wt")).use { image.writePng(it) }
            }
        }
    }
    private val power = requireNotNull(app.getSystemService(PowerManager::class.java))
    internal var saver by mutableStateOf(power.isPowerSaveMode)
        private set
    internal val lightMode get() = options.battery.active(saver)
    private val powerChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { saver = power.isPowerSaveMode }
    }
    // A chat model kept for the next reply goes when Android asks for memory. That includes the app leaving
    // the screen. A reply that is running finishes first.
    private val memoryWatch = object : android.content.ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = keptReply.release()
        override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
        @Deprecated("Deprecated in Java") override fun onLowMemory() = keptReply.release()
    }
    init {
        ContextCompat.registerReceiver(app, powerChanges, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        saver = power.isPowerSaveMode
        selectionGate.register(localIdle)
        app.registerComponentCallbacks(memoryWatch)
    }
    override fun onCleared() {
        runCatching { running?.cancelProcess() }
        selectionGate.unregister(localIdle)
        getApplication<Application>().unregisterReceiver(powerChanges)
        getApplication<Application>().unregisterComponentCallbacks(memoryWatch)
        keptReply.release()
        super.onCleared()
    }

    internal var appearance by mutableStateOf(Appearance.load(prefs.all))
        private set
    internal fun applyAppearance(value: Appearance) {
        appearance = value
        prefs.edit {
            putBoolean("reduceFire", value.reduced)
            putBoolean("largeChat", value.large)
            putBoolean("formatChat", value.formatted)
        }
    }

    internal var options by mutableStateOf(ReplyOptions(
        Recall.entries.find { it.name == prefs.getString("recall", null) } ?: Recall.Standard,
        Style.entries.find { it.name == prefs.getString("style", null) } ?: Style.Default,
        Length.entries.find { it.name == prefs.getString("length", null) } ?: Length.Default,
        prefs.getString("instructions", "").orEmpty(),
        BatteryMode.entries.find { it.name == prefs.getString("battery", null) } ?: BatteryMode.Off,
        savedRepetition(prefs.getString("repetition", null), prefs.getBoolean("repetitionChosen", false)),
        keepLoaded = prefs.getBoolean("keepLoaded", false),
        reviewEach = prefs.getBoolean("reviewEach", true)
    ))
        private set
    private var presets by mutableStateOf(prefs.all.filterKeys { it.startsWith("reply:") })
    internal val activePreset get() = if (temporary) null else active?.preset(presets)

    internal fun setBatteryMode(mode: BatteryMode) {
        if (busy || options.battery == mode) return
        options = options.copy(battery = mode)
        prefs.edit { putString("battery", mode.name) }
    }

    internal fun configure(value: ReplyOptions, model: LocalModel?, preset: ModelPreset?): Boolean {
        if (busy || value.instructions.length > 500 || active != model) return false
        options = value.copy(instructions = value.instructions.trim())
        prefs.edit {
            putString("recall", options.memory.name)
            putString("style", options.style.name)
            putString("length", options.length.name)
            putString("instructions", options.instructions)
            putString("battery", options.battery.name)
            putString("repetition", options.repetition.name)
            putBoolean("repetitionChosen", true)
            putBoolean("keepLoaded", options.keepLoaded)
            putBoolean("reviewEach", options.reviewEach)
            if (model != null) putString(model.presetKey, preset?.encode())
        }
        presets = prefs.all.filterKeys { it.startsWith("reply:") }
        if (!options.keepLoaded) keptReply.release()
        return true
    }

    private val logs = File(root, "chats")
    var installed by mutableStateOf((catalog + prefs.getStringSet("extras", emptySet()).orEmpty().mapNotNull(::parseModel))
        .distinctBy { it.sha }.filter { it.location(root).length() == it.size })
        private set
    var active by mutableStateOf(installed.find { it.key == prefs.getString("model", "") } ?: installed.firstOrNull())
        private set
    var history by mutableStateOf<List<ThreadLog>>(emptyList())
        private set
    // Saved chat files that cannot be read. They stay on disk until the owner removes one.
    internal var damagedChats by mutableStateOf<List<File>>(emptyList())
        private set
    // Files that failed for another reason, and a listing that failed. Try again reads these again.
    private var unreadableChats by mutableStateOf<List<File>>(emptyList())
    private var listFailed by mutableStateOf(false)
    internal val chatsFailed get() = listFailed || unreadableChats.isNotEmpty()
    // Chat files on disk that are not read yet. Load older chats reads the next batch.
    internal var olderChats by mutableStateOf<List<ShelfFile>>(emptyList())
        private set
    internal var loadingOlder by mutableStateOf(false)
        private set
    var thread by mutableStateOf(ThreadLog())
        private set
    // The message field. Emptying it also removes the copy that draft recovery keeps for a restart.
    private var draftText by mutableStateOf("")
    var draft: String
        get() = draftText
        set(value) {
            val emptied = emptiesMessage(draftText, value)
            draftText = value
            if (emptied) keepUnsent()
        }
    var source by mutableStateOf<Passage?>(null)
    var pending by mutableStateOf("")
        private set
    var streaming by mutableStateOf("")
        private set
    var downloading by mutableStateOf<LocalModel?>(null)
        private set
    var percent by mutableIntStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
    internal var models by mutableStateOf<ModelTab?>(null)
    var recent by mutableStateOf(false)
    private var job: Job? = null
    private var transfer: Job? = null
    @Volatile private var running: Conversation? = null
    val busy get() = pending.isNotEmpty()

    // With Home draft recovery on, the message being written and a sent question that has no reply yet are
    // kept on this phone, so they come back if the app's process ends. Never from a temporary chat.
    // Declared above init: restoreUnsent() runs from there and uses these before its first pause.
    private val unsent = UnsentMessage(File(app.noBackupFilesDir, DRAFTS_FILE))
    // One write at a time, in the order asked for.
    private val unsentIO = Dispatchers.IO.limitedParallelism(1)
    private var restoredText by mutableStateOf<String?>(null)
    // File time of each chat as it was read. A chat that is saved again is taken out, and then lists on top.
    private val chatTimes = java.util.concurrent.ConcurrentHashMap<String, Long>()

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { clearInterruptedImport(root) }
            refresh()
            try {
                bitmap = withContext(Dispatchers.IO) { gallery.readLatest()?.let { decodeGalleryImage(it, 1) } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn’t open the latest image." }
            try {
                kept = withContext(Dispatchers.IO) { gallery.entries() }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn’t load the gallery." }
            finally { imageWorking = false }
        }
        startChats()
        restoreUnsent()
    }

    // Start-up reads the newest chats, then pinned and project chats beyond them. Other chats wait in olderChats.
    internal fun startChats() {
        viewModelScope.launch {
            try {
                val (start, headFailed) = withContext(Dispatchers.IO) {
                    val failed = mutableListOf<File>()
                    val start = shelfStart(chatFiles()) { f ->
                        try { chatHead(f.file) } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed += f.file; ChatHead(pinned = false, project = false) }
                    }
                    start to failed
                }
                listFailed = false
                unreadableChats = headFailed
                olderChats = start.older.filter { it.file !in headFailed }
                readChatBatch(start.load.map { it.file })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { listFailed = true }
        }
    }

    // Reads one batch on Dispatchers.IO. A file that cannot be read is kept for Try again, never moved.
    private suspend fun readChatBatch(files: List<File>) {
        val (read, times) = withContext(Dispatchers.IO) {
            shelfRead(files) { readChat(it) } to files.associate { it.nameWithoutExtension to it.lastModified() }
        }
        val listed = history.map { it.id }.toSet()
        for (chat in read.chats) if (chat.id !in listed) times[chat.id]?.let { chatTimes[chat.id] = it }
        history = mergeChats(history, read.chats, chatTimes) { it.id }
        damagedChats = (damagedChats + read.damaged).distinct()
        unreadableChats = unreadableChats + read.unreadable
    }

    // A failed listing starts over. Unreadable files are read again. Older chats stay where they are.
    internal fun retryChats() {
        if (listFailed) { startChats(); return }
        val files = unreadableChats
        unreadableChats = emptyList()
        viewModelScope.launch { readChatBatch(files) }
    }

    // The next batch of older chats: up to 150 chats or 4 MB, newest first.
    internal fun loadOlderChats() {
        if (loadingOlder || olderChats.isEmpty()) return
        val batch = olderChats.take(shelfBatchEnd(olderChats))
        loadingOlder = true
        viewModelScope.launch {
            try {
                readChatBatch(batch.map { it.file })
                olderChats = olderChats.drop(batch.size)
            } finally { loadingOlder = false }
        }
    }

    // Newest first. A folder that exists but cannot be listed is an error, not an empty history.
    private fun chatFiles(): List<ShelfFile> {
        if (!logs.exists()) return emptyList()
        val listed = logs.listFiles() ?: throw java.io.IOException("Chat folder cannot be listed.")
        return listed.filter { it.extension == "json" }.map { ShelfFile(it, it.lastModified(), it.length()) }
            .sortedByDescending { it.modified }
    }

    private fun readChat(f: File): ThreadLog = try {
        val rows = JSONArray(decodeSavedChat(AtomicFile(f).readFully()))
        ThreadLog(f.nameWithoutExtension, List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Turn(question = row.getString("q"), answer = row.getString("a"), model = row.getString("m"),
                reference = row.optString("r"), excerpt = row.optString("excerpt"), details = row.optString("details"),
                sourceCount = row.optInt("sourceCount", 1).coerceIn(1, 3), links = decodeLinks(row.optString("linksV1")),
                partial = row.optBoolean("partial", false), evidenceScope = row.optString("evidenceScope"),
                partialSearch = row.optBoolean("partialSearch", false), passagesOnly = row.optBoolean("passagesOnly", false))
        }, rows.optJSONObject(0)?.optString("title").orEmpty(),
            rows.optJSONObject(0)?.optBoolean("pinned") ?: false,
            rows.optJSONObject(0)?.optString("project").orEmpty())
    } catch (e: org.json.JSONException) { throw IllegalArgumentException("Not a saved chat.", e) }

    // Only after the owner confirms. Deletes the one file, nothing else.
    internal fun removeDamagedChat(file: File) {
        if (file !in damagedChats) return
        AtomicFile(file).delete()
        if (file.exists()) { error = "Could not remove this chat file."; return }
        damagedChats = damagedChats - file
    }

    internal var historyJump by mutableStateOf<Int?>(null)
        private set

    internal val work get() = ChatWork(thread.id, draft, source)

    internal var memoryPanel by mutableStateOf<MemoryPanel?>(null)
        private set
    internal fun showMemory(panel: MemoryPanel?) {
        if (panel != null) {
            if (temporary || busy || organizing || memoryPanel != null) return
            cancelReview()
        }
        memoryPanel = panel
    }

    internal val temporary get() = thread.temporary
    internal var reviewChoice by mutableStateOf<TurnChoice?>(null)
    internal val reviewing get() = reviewChoice != null

    internal fun cancelReview() { reviewChoice = null }

    private var priorChat: ThreadLog? = null
    private var priorJump: Int? = null

    internal fun switchPrivacy(reviewed: ChatWork): Boolean {
        if (reviewed != work || organizing || reviewing || dictating || memoryPanel != null) return false
        if (!temporary && (active == null || downloading != null)) return false
        val next = thread.switchPrivacy(reviewed, busy, priorChat) ?: return false
        val jump = priorJump
        priorChat = thread.takeUnless { it.temporary }
        priorJump = historyJump.takeUnless { temporary }
        thread = next
        draft = ""; source = null; recent = false; historyJump = jump
        job = null
        return true
    }

    internal fun open(log: ThreadLog = ThreadLog(), at: Int? = null, discard: ChatWork? = null): Boolean {
        if (temporary || log.temporary || reviewing || busy || organizing || !work.permits(discard)) return false
        historyJump = at?.takeIf { it in log.turns.indices }
        thread = log; draft = ""; source = null; recent = false
        return true
    }

    internal fun revisit(index: Int, retry: Boolean, sources: List<ShelfSource>) {
        val original = thread
        if (temporary || reviewing || busy || organizing || work.occupied || index !in original.turns.indices) return
        val turn = original.turns[index]
        if (turn.passagesOnly) return
        val edit = original.revisit(index)
        val model = active
        viewModelScope.launch {
            // Retry must not bypass the scope and original checks used by Follow-up.
            val permitted = edit.source == null || try {
                turn.checkedSources(getApplication<Application>(), original.project, sources) == edit.source
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { false }
            catch (_: OutOfMemoryError) { false }
            if (thread !== original || (retry && model != active) || !open(edit.branch)) return@launch
            draft = edit.question
            if (!permitted) {
                error = "Original unavailable, changed or outside this project. Review the saved sources before sending."
                return@launch
            }
            source = edit.source
            if (retry) send()
        }
    }

    // Unsaved text of open dialogs. Held here, never in saved state, so a rotation keeps what was typed.
    internal var replyEdit by mutableStateOf<ReplyEdit?>(null)
    internal var organizeEdit by mutableStateOf<OrganizeEdit?>(null)
    internal var photoQuestion by mutableStateOf<PhotoQuestion?>(null)

    internal var organizing by mutableStateOf(false)
        private set

    internal fun organize(log: ThreadLog, name: String, pin: Boolean, project: String, done: () -> Unit) {
        if (temporary || reviewing || busy || organizing || log.temporary || log !in history || log.turns.isEmpty()) return
        val updated = log.organized(name, pin, project)
        if (thread.id == log.id && updated.project != log.project && work.occupied) {
            error = "Finish or clear your draft and detach any passage before changing projects."
            return
        }
        organizing = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { save(updated) }
                history = history.map { if (it.id == log.id) updated else it }
                if (thread.id == log.id) thread = updated
                done()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn’t update this chat. Check free space and try again." }
            finally { organizing = false }
        }
    }

    internal fun forget(log: ThreadLog, reviewed: ChatWork) {
        if (temporary || reviewing || busy || organizing || log !in history || reviewed != work) return
        AtomicFile(File(logs, "${log.id}.json")).delete()
        if (File(logs, "${log.id}.json").exists()) { error = "Could not remove this chat."; return }
        history = history - log
        if (log.id == thread.id) open(discard = reviewed)
    }

    fun select(model: LocalModel) {
        if (model !in installed || busy) return
        // What is kept belongs to the model that is being left.
        if (model != active) keptReply.release()
        active = model
        prefs.edit().putString("model", model.key).apply()
        models = null
    }

    var progressLabel by mutableStateOf("")
        private set
    val savedHashes get() = buildSet {
        addAll(installed.map { it.sha })
        addAll(visionParts.map { it.sha })
        if (pictureReady) add(pictureModel.sha)
        if (voiceReady) add(voiceModel.sha)
    }

    // Keep the pinned source for search results even after leaving the search or restarting.
    private var pendingModels by mutableStateOf(prefs.getStringSet("pendingModels", emptySet()).orEmpty()
        .mapNotNull(::parseModel).filter { it.revision.matches(Regex("[0-9a-f]{40}")) && it.partial(root).length() > 0 })
    val pausedModels get() = (catalog + pictureModel + voiceModel + pendingModels).distinctBy { it.key }
        .filter { (capacity.partials[it.key] ?: 0L) > 0 && !present(it) }

    private fun rememberTransfer(model: LocalModel, keep: Boolean) {
        if (model in visionFiles || model in catalog || model == pictureModel || model == voiceModel) return
        pendingModels = pendingModels.filterNot { it.key == model.key } + listOfNotNull(model.takeIf { keep })
        prefs.edit().putStringSet("pendingModels", pendingModels.map { it.metadata() }.toSet()).apply()
    }

    fun discardDownload(model: LocalModel) {
        if (downloading != null) return
        if (model.discardPartial(root)) rememberTransfer(model, false)
        else error = "Couldn’t discard the partial download."
        refresh()
    }

    internal var importing by mutableStateOf(false)
        private set

    internal fun importModel(model: LocalModel, uri: android.net.Uri) {
        refresh()
        if (uri.scheme != "content" || !model.isGgufChat() || !transferIdle || present(model) ||
            capacity.savedBytes(model) > 0 || !fit(model).allowed) {
            error = "Can’t import now. Check the selected file, running tasks, memory and storage."
            return
        }
        downloading = model
        importing = true
        progressLabel = "Importing · "
        percent = 0
        transfer = viewModelScope.launch {
            var committed = false
            try {
                withContext(Dispatchers.IO) {
                    // Count only available blocks; don't ask Android to evict other apps' caches.
                    model.importGguf(root, {
                        checkNotNull(getApplication<Application>().contentResolver.openInputStream(uri))
                    }, { android.os.StatFs(root.absolutePath).availableBytes }) { count ->
                        ensureActive()
                        percent = (count * 100 / model.size).toInt()
                    }
                    committed = true
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error = "Couldn’t import ${model.file}. Check the exact version, access and free space. Existing files weren’t replaced."
            } finally {
                if (committed && !present(model)) {
                    installed = installed + model
                    if (active == null) select(model)
                    android.widget.Toast.makeText(getApplication<Application>(), "Model imported and verified.",
                        android.widget.Toast.LENGTH_SHORT).show()
                }
                importing = false
                downloading = null
                progressLabel = ""
                refresh()
            }
        }
    }

    fun download(model: LocalModel) = downloadBatch(listOf(model), activate = true)

    // One answer on a metered connection covers the whole batch.
    internal var meteredAsk by mutableStateOf<MeteredAsk?>(null)
        private set

    internal fun allowMetered() {
        val ask = meteredAsk ?: return
        meteredAsk = null
        downloadBatch(ask.files, ask.activate, approved = true)
    }

    internal fun cancelMetered() { meteredAsk = null }

    private fun meteredNow(): Boolean? = runCatching {
        getApplication<Application>().getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered
    }.getOrNull()

    fun downloadBatch(chosen: List<LocalModel>, activate: Boolean = false, approved: Boolean = false) {
        if (!transferIdle) return
        refresh()
        val plan = capacity.plan(chosen, savedHashes)
        if (!plan.ready) { error = "Check available memory and storage, then choose models again."; return }
        if (needsMeteredAnswer(meteredNow(), approved)) {
            meteredAsk = MeteredAsk(chosen, activate, plan.bytes)
            return
        }
        val files = plan.files
        downloading = files.first()
        batch = LeftDownload(files, activate)
        leftDownload = null
        val queue = PreparationQueue(root)
        transfer = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { queue.enqueue(files) }
                files.forEachIndexed { i, model ->
                    ensureActive()
                    downloading = model
                    batch = LeftDownload(files.drop(i), activate)
                    progressLabel = if (files.size > 1) "${i + 1}/${files.size}  ·  " else ""
                    percent = (capacity.savedBytes(model) * 100 / model.size).toInt()
                    rememberTransfer(model, true)
                    try {
                        withContext(Dispatchers.IO) {
                            // Persist discovery metadata before publication so process death after
                            // rename cannot orphan a verified model. Startup still requires the file.
                            if (model !in catalog && model !in visionFiles && model != voiceModel && model != pictureModel) {
                                val extras = prefs.getStringSet("extras", emptySet()).orEmpty() + model.metadata()
                                check(prefs.edit().putStringSet("extras", extras).commit())
                            }
                            ensureActive()
                            model.download(root) { count ->
                                ensureActive()
                                percent = (count * 100 / model.size).toInt()
                            }
                            queue.finish(model)
                        }
                    } finally {
                        // Cancellation can arrive after the verified file was renamed.
                        if (model.partial(root).length() == 0L) rememberTransfer(model, false)
                        if (model.location(root).length() == model.size && !present(model)) {
                            if (model in visionFiles) visionParts = visionParts + model
                            else if (model == voiceModel) voiceReady = true
                            else if (model == pictureModel) pictureReady = true else {
                                installed = installed + model
                                persistModels()
                                if (activate || active == null) select(model)
                            }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: ChecksumFailure) { error = e.message }
            catch (_: Exception) {
                val retry = if ((downloading?.partial(root)?.length() ?: 0L) > 0)
                    "Check storage and access. Resume in Offline setup or discard unrecognized partials in Models."
                else "Check connection, access and free space. Review the queue in Models → Offline setup."
                error = "Couldn’t finish ${downloading?.name}. $retry"
            }
            finally { downloading = null; batch = null; progressLabel = ""; pausing = false; refresh() }
        }
    }

    // The rest of the running batch, current file first: what Resume restarts after the app was left.
    private var batch: LeftDownload? = null
    // Set when leaving the app paused a download. The next visit shows it once. Nothing restarts by itself.
    internal var leftDownload by mutableStateOf<LeftDownload?>(null)
        private set

    // The app left the screen. Downloads run only in the visible app. An import keeps running, and so does a chat
    // reply: stopping it would throw away an answer the user asked for and is waiting on. No service holds
    // either, so Android may end them with the app. docs/phase-13.md says so.
    internal fun pauseForLeaving() {
        keepUnsent()
        if (importing) return
        val job = transfer ?: return
        if (pausesTransfer(job.isActive, importing)) leftDownload = batch
        cancelDownload()
    }

    internal fun resumeLeft() {
        val left = leftDownload ?: return
        if (!transferIdle) return
        leftDownload = null
        downloadBatch(left.files, left.activate)
    }

    internal fun dismissLeft() { leftDownload = null }

    private fun persistModels() {
        prefs.edit().putStringSet("extras", installed.filterNot { it in catalog }.map { it.metadata() }.toSet()).apply()
    }

    // Sizes of the compiled LiteRT caches by model key. Read off the main thread when Models opens or a model goes.
    private var cacheSizes by mutableStateOf<Map<String, Long>>(emptyMap())
    internal fun cacheBytes(model: LocalModel) = cacheSizes[model.key] ?: 0L
    internal fun measureCaches() {
        val models = installed
        viewModelScope.launch { cacheSizes = withContext(Dispatchers.IO) { liteRtCacheSizes(liteRtCache, models) } }
    }

    fun uninstall(model: LocalModel) {
        if (!transferIdle || !present(model)) return
        keptReply.release()
        val removal = model.remove(root, liteRtCache)
        measureCaches()
        when (removal) {
            ModelRemoval.CacheLeft -> { error = "Could not remove the compiled cache for this model. The model is still installed. Try again."; return }
            ModelRemoval.ModelLeft -> { error = "Could not remove this model."; return }
            ModelRemoval.Removed -> Unit
        }
        refresh()
        if (model in visionFiles) { visionParts = visionParts - model; return }
        if (model == voiceModel) { voiceReady = false; return }
        if (model == pictureModel) { pictureReady = false; return }
        measurements.remove(model.key)
        installed = installed - model
        if (active == model) {
            active = installed.firstOrNull()
            prefs.edit().putString("model", active?.key).apply()
        }
        persistModels()
    }

    var keywords by mutableStateOf("")
        private set

    internal fun editSearch(value: String) {
        clearSearch()
        keywords = value.take(140)
    }

    internal var browserTab by mutableStateOf(ModelTab.Text)
        private set
    internal fun showTab(tab: ModelTab) {
        editSearch("")
        browserTab = tab
    }
    internal var repos by mutableStateOf<List<HubHit>?>(null)
    var repo by mutableStateOf<String?>(null)
    var choices by mutableStateOf<List<LocalModel>>(emptyList())
    var searching by mutableStateOf(false)
    private var lookup: Job? = null

    fun clearSearch() {
        lookup?.cancel(); searching = false; repos = null; choices = emptyList(); repo = null
    }

    internal fun findModels(id: String? = null, order: Ranking = Ranking.Smart) {
        val query = keywords.trim()
        val tab = browserTab
        if (searching) return
        searching = true; repo = id; choices = emptyList()
        lookup = viewModelScope.launch {
            try {
                if (id == null) repos = withContext(Dispatchers.IO) { searchHub(query, tab, order) }
                else choices = withContext(Dispatchers.IO) { modelFiles(id) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { ensureActive(); error = "Couldn’t access Hugging Face. Check the name and your connection."; repo = null }
            finally { if (isActive) searching = false }
        }
    }

    // Stays true until the transfer has really stopped, so the row can say Pausing… during a stalled read.
    var pausing by mutableStateOf(false)
        private set

    fun cancelDownload() {
        val job = transfer ?: return
        if (pausesTransfer(job.isActive, importing)) pausing = true
        job.cancel()
    }
    private var generation by mutableStateOf<PartialReplyChoice?>(null)
    internal val canStop get() = generation != null
    internal var stopped by mutableStateOf<PartialReplyChoice?>(null)
        private set
    internal var savingReply by mutableStateOf(false)
        private set
    // A finished reply whose chat could not be saved. Held until Save again succeeds or Discard.
    internal var unsaved by mutableStateOf<UnsavedReply?>(null)
        private set

    fun stop() {
        val request = generation ?: return
        if (!request.request(streaming)) return
        generation = null
        job?.cancel()
        runCatching { running?.cancelProcess() }
    }

    private var pendingReview: TurnReview? = null

    private fun clearReply() {
        pendingReview = null
        generation = null
        stopped = null
        pending = ""
        streaming = ""
        savingReply = false
        unsaved = null
        keepUnsent()
    }

    // True until the restored text is changed or sent.
    internal val restored get() = restoredText != null && draft == restoredText

    internal fun keepUnsent() {
        val text = unsentText(temporary, draft, pending)
        viewModelScope.launch(unsentIO + NonCancellable) { runCatching { unsent.keep(text) } }
    }

    private fun restoreUnsent() {
        viewModelScope.launch {
            val text = withContext(unsentIO) { runCatching { unsent.take() }.getOrNull() } ?: return@launch
            if (draft.isEmpty() && !busy && !temporary) {
                draft = text
                restoredText = text
            }
        }
    }

    private suspend fun publish(updated: ThreadLog) {
        val review = checkNotNull(pendingReview)
        check(thread.id == updated.id && review.temporary == updated.temporary)
        review.record(updated, { history }, { history = it }) { log ->
            withContext(NonCancellable + Dispatchers.IO) { save(log) }
        }
        thread = updated
        source = null
    }

    internal fun resolveStop(request: PartialReplyChoice, keep: Boolean) {
        if (request !== stopped) return
        if (!keep) {
            if (!request.discard()) return
            draft = request.draft
            clearReply()
            return
        }
        val updated = request.beginKeep(thread) ?: return
        savingReply = true
        viewModelScope.launch {
            try {
                publish(updated)
                clearReply()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                request.saveFailed()
                error = "Couldn’t save the partial answer. Check storage and try again."
            } finally { savingReply = false }
        }
    }

    // Save again runs the same publish, with the same checks, as the first attempt.
    internal fun saveUnsaved(choice: UnsavedReply) {
        if (choice !== unsaved) return
        val log = choice.beginSave() ?: return
        savingReply = true
        viewModelScope.launch {
            var saved = false
            try {
                publish(log)
                choice.saved()
                clearReply()
                saved = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
            finally {
                // Any save that did not finish returns the choice to Open, so Save again or Discard stays possible.
                if (!saved) { choice.failedAgain(); savingReply = false }
            }
        }
    }

    // Discard puts the question and its passage back in the message field, as a failed save always did.
    internal fun discardUnsaved(choice: UnsavedReply) {
        if (choice !== unsaved || !choice.discard()) return
        draft = choice.draft
        source = choice.source
        clearReply()
    }

    // Home creates an independent history entry. Never displace an unsent chat.
    internal fun keepPassages(question: String, packet: Passage): Boolean {
        if (temporary || reviewing || packet.suggestionOnly || question.isBlank() || question.length > 1500) return false
        val turn = packet.snapshot(question, "")
        if (busy || organizing || work.occupied || turn.reusePacket("", null) == null) {
            error = "Finish the current chat action or clear its draft before saving a new chat."
            return false
        }
        // Never let a later reply inherit an unverified passage. Keep the empty chat’s
        // ID separate too: the write may have finished even if read-back failed.
        val pendingChat = ThreadLog()
        if (!open(pendingChat)) return false
        writeEvidence(pendingChat) { ThreadLog(turns = listOf(turn)) }
        return true
    }

    internal fun rememberLocation(index: Int, expected: Turn, part: Int, choice: ShelfSource) {
        val log = thread
        if (temporary || reviewing || busy || organizing || log.turns.getOrNull(index) !== expected || log !in history) return
        writeEvidence(log) {
            require(expected.evidenceScope == fingerprint(log.project))
            val updated = requireNotNull(expected.relinked(part, choice) { ensureActive() })
            if (log.project.isNotEmpty()) {
                // Several files may have moved. Verify this replacement now and the full set at reuse.
                val link = updated.links[part]
                require(ProjectSources(root, log.project).load().versions[link.key] == link.edition.ifEmpty { link.digest })
            }
            log.copy(turns = log.turns.toMutableList().apply { set(index, updated) })
        }
    }

    private fun writeEvidence(original: ThreadLog, prepare: CoroutineScope.() -> ThreadLog) {
        organizing = true
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) { prepare().also { ensureActive(); save(it) } }
                history = listOf(updated) + history.filterNot { it.id == updated.id }
                if (thread === original) thread = updated
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Evidence not saved. Check edition, project selection and free space. Your excerpt is unchanged." }
            finally { organizing = false }
        }
    }

    private fun save(log: ThreadLog) {
        check(!log.temporary)
        chatTimes.remove(log.id)
        logs.mkdirs()
        val output = AtomicFile(File(logs, "${log.id}.json"))
        val rows = JSONArray()
        log.turns.forEach { rows.put(JSONObject().put("q", it.question).put("a", it.answer).put("m", it.model).put("r", it.reference).put("excerpt", it.excerpt).put("details", it.details).put("sourceCount", it.sourceCount)
            .put("linksV1", it.links.encodeLinks()).put("partial", it.partial).put("evidenceScope", it.evidenceScope)
            .put("partialSearch", it.partialSearch).put("passagesOnly", it.passagesOnly)) }
        rows.getJSONObject(0).put("title", log.title).put("pinned", log.pinned).put("project", log.project)
        val bytes = rows.toString().toByteArray()
        val stream = output.startWrite()
        try {
            stream.write(bytes)
            output.finishWrite(stream)
        } catch (e: Exception) { output.failWrite(stream); throw e }
        // AtomicFile can log a failed rename without throwing. Verify before
        // publishing any turn, relinking evidence or dismissing a Keep decision.
        output.openRead().use { input ->
            val buffer = ByteArray(8192)
            var offset = 0
            while (offset < bytes.size) {
                val count = input.read(buffer)
                check(count > 0 && count <= bytes.size - offset)
                for (i in 0 until count) check(buffer[i] == bytes[offset++])
            }
            check(input.read() == -1)
        }
    }

    fun send() {
        if (reviewing || memoryPanel != null || !engineIdle || organizing || draft.isBlank() || draft.length > 1500) return
        val model = active ?: run { models = ModelTab.Text; return }
        if (!canRun(model)) return
        reviewOrSend(model)
    }

    // Send, Home handoff and retry. Next reply opens when there is something to choose; otherwise the message goes out.
    private fun reviewOrSend(model: LocalModel) {
        val choice = TurnChoice(thread.project)
        val usual = model.reviewTurn(options, activePreset, rules, thread, power.isPowerSaveMode, draft, source,
            temporary, choice, emptyList(), System.currentTimeMillis())
        if (usual.sendsDirectly(thread.project, options.reviewEach)) startReply(model, work, usual)
        else reviewChoice = choice
    }

    // Reply settings → Preview next reply. The same review, also when Send would skip it.
    internal fun previewReply() {
        if (temporary || reviewing || memoryPanel != null || !engineIdle || organizing || draft.isBlank() || draft.length > 1500) return
        val model = active ?: return
        if (canRun(model)) reviewChoice = TurnChoice(thread.project)
    }

    internal fun stopVoiceReply(expected: Job) {
        if (job === expected && expected.isActive) stop()
    }

    // Only the visible chat, with no attachments or navigation to model setup.
    internal fun voiceReply(threadId: String, expected: String, session: VoiceTurns, ticket: Long): Job? {
        val model = active ?: return null
        if (temporary || reviewing || thread.id != threadId || draft != expected || source != null ||
            !engineIdle || organizing || !canRun(model)) return null
        val reviewed = work
        val turn = model.voiceTurn(options, activePreset, rules, thread, power.isPowerSaveMode,
            reviewed, session, ticket) ?: return null
        startReply(model, reviewed, turn)
        return job
    }

    internal fun sendWaiting(home: HomeComposer, model: LocalModel): Boolean = home.deliver(model, active) { text, guide ->
        if (!engineIdle || organizing || importing || model !in installed || draft.isNotEmpty() || source != null ||
            !canRun(model)) return@deliver false
        if (!open()) return@deliver false
        draft = text
        source = guide
        reviewOrSend(model)
        true
    }

    internal fun confirmReply(model: LocalModel, reviewed: ChatWork, choice: TurnChoice,
                              facts: List<ProjectFact>, preview: TurnReview) {
        if (reviewChoice !== choice || !engineIdle || organizing || memoryPanel != null ||
            model != active || reviewed != work || !canRun(model)) return
        val systemSaver = power.isPowerSaveMode
        val current = model.reviewTurn(options, activePreset, rules, thread, systemSaver, draft, source,
            temporary, choice, facts, System.currentTimeMillis())
        if (!current.valid || current != preview) {
            error = "Context changed. Review your choices again."
            return
        }
        cancelReview()
        startReply(model, reviewed, preview)
    }

    private fun startReply(model: LocalModel, reviewed: ChatWork, current: TurnReview) {
        check(current.valid && current.temporary == temporary && reviewed == work)
        pendingReview = current
        val originalDraft = reviewed.draft
        val question = originalDraft.trim()
        val ref = current.source
        val limited = current.limited
        val plan = current.reply
        val (settings, prompt, recalled) = plan
        val start = android.os.SystemClock.elapsedRealtime()
        historyJump = null
        val project = thread.project
        val request = PartialReplyChoice(originalDraft, model.name, ref, project)
        generation = request
        pending = question; draft = ""; source = ref; streaming = ""
        // Before the model runs: a long reply is when Android is most likely to end the app.
        keepUnsent()
        job = viewModelScope.launch {
            var published = false
            var keeping = false
            try {
                if (ref != null && project.isNotEmpty() && !withContext(Dispatchers.IO) {
                        ProjectSources(root, project).load().allows(ref)
                    }) {
                    error = "The passage is no longer selected. Review project files before sending."
                    return@launch
                }
                var reason = "LiteRT · end reason unavailable"
                val answer = withContext(Dispatchers.Default) {
                    if (model.isGgufChat()) {
                        val keep = getApplication<Application>().capacity()
                            .keepsReply(settings.keepLoaded, current.temporary, model) {
                                keptModel.holds(model.location(root), NativeCpu.kept())
                            }
                        val generated = model.generateGguf(root, settings, recalled, prompt, keep = keep) { output ->
                            request.preview(output)?.let { streaming = it }
                        }
                        reason = generated.stop.label
                        return@withContext generated.usable(settings.ggufLimit, false)
                    }
                    keptReply.release()
                    val previous = recalled.flatMap { listOf(Message.user(it.question), Message.model(it.answer)) }
                    val cfg = EngineConfig(modelPath = model.location(root).absolutePath,
                        backend = Backend.CPU(), cacheDir = liteRtCache.path)
                    Engine(cfg).use { engine ->
                        engine.initialize()
                        ensureActive()
                        val config = ConversationConfig(
                            initialMessages = previous,
                            systemInstruction = settings.instructions.takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
                            samplerConfig = settings.style.heat?.let { SamplerConfig(topK = 20, topP = 0.9, temperature = it) },
                            maxOutputToken = settings.length.tokens
                        )
                        engine.createConversation(config).use { chat ->
                            running = chat
                            val text = StringBuilder()
                            try {
                                ensureActive()
                                chat.sendMessageAsync(prompt).collect { chunk ->
                                    ensureActive()
                                    text.append(chunk.toString())
                                    request.preview(text)?.let { streaming = it }
                                }
                            } finally { running = null }
                            text.toString().trim().also { check(it.isNotEmpty()) }
                        }
                    }
                }
                ensureActive()
                generation = null
                val reply = reviewedReply(question, answer, model.name, ref, project)
                if (reply == null) {
                    val reason = withheldReason(question, answer, checkNotNull(ref), project)
                    error = "Explanation withheld. $reason. Tap the attachment to read the passages."
                    return@launch
                }
                savingReply = !current.temporary
                if (!current.temporary) success(model)
                val seconds = (android.os.SystemClock.elapsedRealtime() - start) / 100
                val summary = "${seconds / 10}.${seconds % 10} s  ·  ${recalled.size} of ${thread.turns.size} prior turns used" +
                    "  ·  ${settings.style}  ·  ${plan.outputLabel}  ·  $reason" +
                    if (limited) "  ·  Battery mode" else ""
                val updated = thread.copy(turns = thread.turns + reply.copy(details = summary))
                try {
                    publish(updated)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (current.temporary) {
                        error = "This chat could not be saved on your phone. Draft restored."
                        return@launch
                    }
                    // Keep the finished reply for Save again or Discard. busy stays on until then.
                    keeping = true
                    savingReply = false
                    val turn = updated.turns.last()
                    unsaved = UnsavedReply(originalDraft, ref, turn, updated)
                    streaming = turn.answer
                    return@launch
                }
                published = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                if (!request.requested) error = "Not enough memory. Try a smaller model."
            } catch (_: LinkageError) {
                if (!request.requested) error = "The local chat engine isn’t available on this phone. Try another model."
            } catch (e: Exception) {
                // Native cancellation can also surface as an ordinary engine exception.
                ensureActive()
                if (!current.temporary) android.util.Log.w("FieldkitChat", "Local inference: ${e.javaClass.simpleName}")
                error = if (model.isGgufChat() && e is IllegalArgumentException)
                    "Too much context. Shorten the question or reduce chat memory."
                else "The model couldn’t reply. Try a shorter message or a different model."
            } finally {
                generation = null
                val partial = request.partial
                if (partial != null) {
                    streaming = partial.answer
                    stopped = request
                } else if (!keeping) {
                    if (!published) {
                        // Recover the exact draft but never reattach an excluded passage.
                        draft = request.draft
                        source = current.source
                    }
                    clearReply()
                }
            }
        }
    }
}