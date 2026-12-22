package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// The page says only the named site is contacted. With this off, LocalModel.fetch follows a redirect
// itself and refuses one that leads to another site.
internal fun openGuideConnection(url: URL) = openFieldkitConnection(url).apply { instanceFollowRedirects = false }

// Null when it cannot be read, which never blocks a download.
private fun Context.meteredNetwork(): Boolean? =
    runCatching { getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull()

// id is null for a problem that belongs to the page and not to one guide.
internal data class GuideProblem(val id: String?, val text: String)

// Failures in a row that end a batch.
private const val BATCH_FAILURES = 3

// Reasons worth their own words.
private class GuideRefusal(val text: String) : Exception(text)

// Which guides are on the phone, and the one download at a time. LibraryModel holds one instance.
// Nothing is stored here: the shelf and the partial files on disk are the record.
internal class GuideDownloads(
    private val shelf: PdfShelf,
    private val staging: File,
    private val catalogue: () -> List<Guide>,
    private val scope: CoroutineScope,
    private val metered: () -> Boolean?,
    private val open: (URL) -> HttpURLConnection = ::openGuideConnection,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    // A guide is on the shelf.
    private val added: () -> Unit = {}
) {
    constructor(app: Context, scope: CoroutineScope, added: () -> Unit) : this(
        PdfShelf(File(app.noBackupFilesDir, "pdf-v1")),
        File(app.noBackupFilesDir, "guide-downloads"),
        { app.assets.open("guides.tsv").bufferedReader().useLines(::parseGuides) },
        scope,
        { app.meteredNetwork() },
        added = added)

    var guides by mutableStateOf(emptyList<Guide>())
        private set
    var onPhone by mutableStateOf(emptyMap<String, PdfBook>())
        private set
    // Bytes already saved for guides that are not on the phone yet.
    var saved by mutableStateOf(emptyMap<String, Long>())
        private set
    var current by mutableStateOf<Guide?>(null)
        private set
    var percent by mutableIntStateOf(0)
        private set
    var pausing by mutableStateOf(false)
        private set
    var problem by mutableStateOf<GuideProblem?>(null)
        private set
    // Waiting for an answer about a metered connection.
    var ask by mutableStateOf<Guide?>(null)
        private set
    // Set when leaving the app paused a download. The next visit shows it once. Nothing restarts by itself.
    var left by mutableStateOf<Guide?>(null)
        private set
    // The rest of a batch, in order. One guide still downloads at a time.
    var queue by mutableStateOf(emptyList<Guide>())
        private set
    var batch by mutableIntStateOf(0)
        private set
    private var leftQueue = emptyList<Guide>()
    private var missed = emptyList<Guide>()
    private var failures = 0
    private var approvedBatch = false
    private var job: Job? = null
    private val looking = Mutex()

    init { refresh() }

    fun refresh() = scope.launch { look() }

    // One look at a time, so an older one never replaces what a newer one found.
    private suspend fun look() = looking.withLock {
        try {
            val known = guides
            val (list, books, parts) = withContext(io) {
                val list = known.ifEmpty { catalogue() }
                // An update can change or drop a guide. Its old saved file has no row, so nothing else would remove it.
                val keys = list.map { it.transfer.key }
                staging.listFiles().orEmpty().filter { old -> ".litertlm" in old.name && keys.none(old.name::startsWith) }
                    .forEach { it.delete() }
                val byId = shelf.books().associateBy { it.file.name.take(36) }
                val books = mutableMapOf<String, PdfBook>()
                val parts = mutableMapOf<String, Long>()
                for (guide in list) {
                    val file = guide.transfer
                    val staged = file.location(staging)
                    val book = byId[guide.shelfId]
                    if (book != null) {
                        // The app can stop between saving a copy and deleting the downloaded one.
                        staged.delete()
                        books[guide.id] = book
                    } else {
                        val bytes = staged.length().takeIf { it > 0 } ?: file.partial(staging).length()
                        if (bytes > 0) parts[guide.id] = bytes
                    }
                }
                Triple(list, books, parts)
            }
            guides = list
            onPhone = books
            saved = parts
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { problem = GuideProblem(null, "Could not read the guides on this phone.") }
    }

    fun start(guide: Guide): Job? {
        if (current != null || guide.id in onPhone) return null
        endBatch()
        return begin(guide, false)
    }

    // Each guide in turn. A guide that fails is named at the end, and the rest go on.
    fun startAll(guides: List<Guide>): Job? {
        if (current != null) return null
        val wanted = guides.filter { it.id !in onPhone }
        if (wanted.isEmpty()) return null
        endBatch()
        batch = wanted.size
        queue = wanted.drop(1)
        return begin(wanted.first(), false)
    }

    private fun endBatch() {
        queue = emptyList()
        batch = 0
        missed = emptyList()
        failures = 0
        approvedBatch = false
    }

    private fun next(guide: Guide, refused: Boolean) {
        if (batch == 0) return
        if (guide.id in onPhone) failures = 0 else { missed = missed + guide; failures++ }
        val following = queue.firstOrNull()
        // A full shelf or phone, or no connection, would fail every guide after this one too.
        if (following != null && !refused && failures < BATCH_FAILURES) {
            queue = queue.drop(1)
            begin(following, approvedBatch)
            return
        }
        val lost = missed + queue
        if (lost.isNotEmpty() && !(refused && batch == 1)) problem = GuideProblem(null,
            (problem?.text?.takeIf { refused }?.plus(" ") ?: "") + (if (lost.size == 1) "1 guide was" else "${lost.size} guides were") +
            " not downloaded: ${lost.joinToString(limit = 3) { it.title }}. Check your connection, then try again. " +
            "If a guide keeps failing, discard its saved part first.")
        endBatch()
    }

    private fun begin(guide: Guide, approved: Boolean): Job? {
        if (current != null) return null
        problem = null
        ask = null
        val file = guide.transfer
        val staged = file.location(staging)
        val complete = staged.length() == guide.bytes
        val have = if (complete) guide.bytes else file.partial(staging).length()
        // A file that is already whole needs no connection.
        if (have < guide.bytes && needsMeteredAnswer(metered(), approved)) {
            ask = guide
            return null
        }
        current = guide
        left = null
        pausing = false
        percent = (have * 100 / guide.bytes).toInt().coerceIn(0, 100)
        var refused = false
        // Started only after it is stored, so that pause always finds the running download.
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                withContext(io) {
                    check(staging.isDirectory || staging.mkdirs())
                    val books = shelf.books()
                    if (books.size >= PDF_BOOKS && books.none { it.file.name.startsWith(guide.shelfId) })
                        throw GuideRefusal("The PDF shelf is full ($PDF_BOOKS copies). " +
                            "Remove one in PDF reader, then try again.")
                    // Room for the rest of the download and for the copy that the shelf makes of it.
                    val need = guide.bytes - have + guide.bytes + STORAGE_RESERVE
                    if (staging.usableSpace <= need) throw GuideRefusal(
                        "Not enough free space. This guide needs ${megabyteLabel(need)} free.")
                    if (!complete) {
                        check(!staged.exists() || staged.delete())
                        file.fetch(staging, URL(guide.url), open) { count ->
                            ensureActive()
                            percent = (count * 100 / guide.bytes).toInt()
                        }
                    }
                    percent = 100
                    staged.inputStream().use { input ->
                        shelf.save(guide.shelfTitle, input, guide.shelfId) { ensureActive() }
                    }
                    staged.delete()
                }
                added()
            } catch (e: CancellationException) { throw e }
            catch (e: GuideRefusal) { refused = true; problem = GuideProblem(guide.id, e.text) }
            catch (_: ChecksumFailure) {
                problem = GuideProblem(guide.id, "The file from ${guide.host} did not match its checksum, " +
                    "so it was not added. " + if (file.partial(staging).exists()) "Discard it, then download it again."
                    else "It was removed. You can download it again.")
            } catch (_: Exception) {
                problem = GuideProblem(guide.id, when {
                    staged.length() == guide.bytes -> "Downloaded, but it could not be added to your guides. " +
                        "Check free space, then tap Resume. Nothing needs downloading again."
                    file.partial(staging).length() > 0 -> "The download from ${guide.host} stopped. " +
                        "Check your connection and free space, then tap Resume. If it keeps failing, discard it."
                    else -> "Could not download from ${guide.host}. Check your connection and free space. " +
                        "The site may be down, may have moved the file or may have refused the request."
                })
            } finally {
                withContext(NonCancellable) { look() }
                // The app was left just as this guide was finished. The rest of the batch still waits for Resume.
                if (left?.id in onPhone.keys) leftNext()
                current = null
                pausing = false
            }
            next(guide, refused)
        }
        job = next
        next.start()
        return next
    }

    fun allowMetered() {
        val guide = ask ?: return
        approvedBatch = true
        begin(guide, true)
    }

    fun cancelMetered() {
        ask = null
        endBatch()
    }

    fun pause() {
        val running = job?.takeIf { current != null && it.isActive } ?: return
        endBatch()
        pausing = true
        running.cancel()
    }

    // The app left the screen. A download runs only in the visible app. A pause the user asked for is not reported.
    fun pauseForLeaving() {
        if (current != null && !pausing) { left = current; leftQueue = queue }
        pause()
    }

    fun resumeLeft() {
        val guide = left ?: return
        if (current != null) return
        val rest = leftQueue
        dismissLeft()
        startAll(listOf(guide) + rest)
    }

    private fun leftNext() {
        left = leftQueue.firstOrNull()
        leftQueue = leftQueue.drop(1)
    }

    fun dismissLeft() {
        left = null
        leftQueue = emptyList()
    }

    fun discard(guide: Guide): Job? {
        if (current?.id == guide.id) return null
        problem = null
        if (left?.id == guide.id) leftNext()
        return scope.launch {
            val removed = withContext(io) {
                val file = guide.transfer
                val staged = file.location(staging)
                (!staged.exists() || staged.delete()) && file.discardPartial(staging)
            }
            if (!removed) problem = GuideProblem(guide.id, "Could not discard the saved part.")
            look()
        }
    }
}
