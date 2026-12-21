package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val scanIO = Mutex()
internal fun Context.scanStore() = ScanStore(File(noBackupFilesDir, "scans-v1"), File(noBackupFilesDir, "pdf-v1"))

internal class ScanSession(private val app: Context, private val scope: CoroutineScope) {
    private val store = app.scanStore()
    private val engine = ScanOcr(app)
    private val cameraFolder = File(app.cacheDir, "scan-camera")
    private val inputFolder = File(app.cacheDir, "scan-pdf")
    private var writer: Job? = null
    private var task by mutableStateOf<Job?>(null)
    var visible by mutableStateOf(false)
    var entries by mutableStateOf(emptyList<ScanEntry>())
        private set
    var books by mutableStateOf(emptyList<PdfBook>())
        private set
    var draft by mutableStateOf<ScanDraft?>(null)
        private set
    var opened by mutableStateOf<ScanEntry?>(null)
    var fromSearch = false
    var match by mutableStateOf("")
    var review by mutableStateOf(false)
    var message by mutableStateOf("")
    var indexWarning by mutableStateOf("")
    var problem by mutableStateOf<String?>(null)
    var installed by mutableStateOf(false)
    var committing by mutableStateOf(false)
    var initialized by mutableStateOf(false)
        private set
    var brokenDraft by mutableStateOf(false)
    var persisting by mutableStateOf(false)
    val busy get() = task != null

    // Photo copies and inputs left by a process that ended are removed when the session starts, which is when the
    // app starts. No draft exists yet.
    private val startup = scope.launch(Dispatchers.IO) {
        scanIO.withLock { cleanScanSources(app.scanSourceFolder(), null); cleanScanLeftovers(app.cacheDir) }
    }

    suspend fun refresh() {
        try {
            var broken = false
            entries = withContext(Dispatchers.IO) { scanIO.withLock { store.entries { broken = true } } }
            indexWarning = if (broken) "Some scan records are damaged and not searchable." else ""
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { indexWarning = "Scan index unavailable. Reopen Library to retry." }
    }

    private fun <T> runTask(failure: String, commit: Boolean = false, work: suspend () -> T, done: (T) -> Unit) {
        if (busy) return
        message = ""
        committing = commit
        task = scope.launch(start = CoroutineStart.LAZY) {
            try {
                writer?.join()
                done(withContext(Dispatchers.IO) { scanIO.withLock { work() } })
            } catch (_: TimeoutCancellationException) { message = "Page timed out. Try a smaller document." }
            catch (_: CancellationException) { message = "Stopped. No new page saved." }
            catch (_: OutOfMemoryError) { message = "Not enough memory. Try a smaller page." }
            catch (_: LinkageError) { message = "English OCR unavailable on this device. Enter text manually." }
            catch (e: ScanRefusal) { message = e.message ?: failure }
            catch (_: Exception) { message = failure }
            finally {
                // Every task ends here, after a success, a failure or a cancel. Only the current draft's copy stays.
                val keep = draft?.source?.file
                withContext(NonCancellable + Dispatchers.IO) { scanIO.withLock { cleanScanSources(app.scanSourceFolder(), keep) } }
                task = null
                committing = false
            }
        }
        task?.start()
    }

    fun cancel() { if (!committing) task?.cancel() }
    fun enter() {
        if (busy) return
        visible = true
        opened = null
        initialized = false
        val needRestore = draft == null
        runTask("Cannot restore the draft or read private storage. Retry before replacing it.", work = {
            // A process may have gone away between picking an input and finishing its copy.
            cleanScanLeftovers(app.cacheDir)
            val restored = if (needRestore) runCatching { store.restore()?.loadImage() } else null
            val list = PdfShelf(File(app.noBackupFilesDir, "pdf-v1")).books()
            Triple(restored, list, engine.problem() to engine.english.validEnglish())
        }) { (restored, list, ocr) ->
            initialized = true
            scope.launch { refresh() }
            brokenDraft = restored?.isFailure == true
            restored?.getOrNull()?.let { draft = it; review = it.page.lines.isNotEmpty() }
            books = list
            problem = ocr.first
            installed = ocr.second
        }
    }
    fun open(entry: ScanEntry, query: String = "") {
        fromSearch = query.isNotEmpty()
        match = query
        opened = entry
        visible = true
        message = ""
    }

    private fun replace(next: ScanDraft, reviewing: Boolean = false) {
        draft?.source?.file?.takeIf { it != next.source?.file }?.delete()
        draft = next
        review = reviewing
        writer?.cancel()
        persisting = true
        writer = scope.launch {
            try {
                withContext(Dispatchers.IO) { scanIO.withLock { ensureActive(); store.keep(next.page, next.png) } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Draft only in memory. Check space and retry before leaving." }
            finally { if (draft === next) persisting = false }
        }
    }
    fun edit(page: ScanPage) { draft?.let { replace(it.edit(page), review) } }
    fun clear() {
        val source = draft?.source?.file
        runTask("Could not remove the draft.", true, { store.discard(); source?.delete() }) {
            draft = null; review = false; brokenDraft = false
        }
    }
    fun remove(entry: ScanEntry) = runTask("Could not remove that copy.", true, { store.remove(entry) }) {
        entries = entries - entry
        if (fromSearch) visible = false
        opened = null
    }
    fun save() {
        val current = draft ?: return
        runTask("Could not save. Check storage and the $SCAN_LIMIT page limit.", true, {
            val saved = store.save(current.page, current.png)
            current.source?.file?.delete()
            saved to runCatching { store.discard() }.isSuccess
        }) { (saved, cleared) ->
            entries = listOf(saved) + entries
            draft = null; review = false
            open(saved)
            if (!cleared) message = "Saved, but the draft could not be removed."
        }
    }

    suspend fun prepareCamera(): Uri = withContext(Dispatchers.IO) {
        // The start-up cleanup removes this folder. It must be over before the capture file is made.
        startup.join()
        check(cameraFolder.deleteRecursively() && cameraFolder.mkdirs())
        val file = File.createTempFile("capture-", ".jpg", cameraFolder)
        FileProvider.getUriForFile(app, "${app.packageName}.scan", file)
    }

    fun photo(uri: Uri?, camera: Boolean = false) {
        runTask("Cannot open photo. Check permission, size (32 MiB) and format (JPEG, PNG or WebP).", work = {
            try { uri?.let { app.scanPhoto(it) } } finally { if (camera) cameraFolder.deleteRecursively() }
        }) { next ->
            if (next == null) message = if (camera) "Camera denied or canceled. Choose a photo or try again." else "Selection canceled."
            else replace(next)
        }
    }
    fun pdf(number: Int, book: PdfBook? = null, uri: Uri? = null) {
        runTask("Cannot read that page. Check page number, access, PDF size (32 MiB) and password protection.", work = {
            if (book != null) app.scanPdf(book, number, true) else {
                require(uri != null && uri.scheme == "content")
                val job = currentCoroutineContext().job
                check(inputFolder.deleteRecursively())
                try {
                    val temp = checkNotNull(app.contentResolver.openInputStream(uri)).use {
                        PdfShelf(inputFolder).save("Manual", it) { job.ensureActive() }
                    }
                    app.scanPdf(temp, number, false)
                } finally { inputFolder.deleteRecursively() }
            }
        }) { replace(it) }
    }
    fun transform(box: ScanBox, rotate: Boolean, degrees: Float = 0f) {
        val current = draft ?: return
        runTask("Cannot transform this page.", work = { current.transform(box, rotate, degrees) }) { next ->
            if (scanCropFellBack(current.source != null, next.source != null, rotate, degrees)) {
                message = "Could not read the original photo. This crop uses the reduced page."
            }
            replace(next)
        }
    }
    fun setup() = runTask("Setup failed or file did not verify. Check connection and space, then retry. Manual entry works offline.", work = {
        engine.download()
    }) { installed = true }

    fun recognize() {
        val current = draft ?: return
        runTask("Cannot recognize this page. Check English setup, crop to fewer than $PDF_TEXT characters, or enter text manually.", work = {
            val lines = engine.recognize(current.bitmap)
            current.edit(current.page.copy(kind = "OCR", lines = lines))
        }) {
            if (it.page.lines.isEmpty()) message = "No readable text. Retake or enter text manually."
            else replace(it, true)
        }
    }
    fun manual() {
        val current = draft ?: return
        val page = current.page
        replace(current.edit(page.copy(kind = "Manual text", lines = listOf(
            ScanLine(ScanBox(0, 0, page.width, page.height), "", 0, edit = "")
        ))), true)
    }
}
