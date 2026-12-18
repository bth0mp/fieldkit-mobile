package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.ParcelFileDescriptor
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.io.File

data class LinkedBook(val uri: Uri, val name: String)

internal suspend fun <T> finishIndex(readStatus: () -> T, done: (T) -> Unit) {
    // Protect the return to the UI dispatcher too, not just the filesystem read.
    withContext(NonCancellable) {
        val state = withContext(Dispatchers.IO) { readStatus() }
        done(state)
    }
}

class LibraryModel(app: Application) : AndroidViewModel(app) {
    private val root = File(app.noBackupFilesDir, "library")
    private val indexes = File(app.noBackupFilesDir, "article-search")
    private fun index(key: String) = ArticleIndex(indexes, key)
    private val resolver = app.contentResolver
    private val links = app.getSharedPreferences("linked-zims", 0)
    var linked by mutableStateOf(listLinks())
        private set
    internal val home = HomeComposer()
    internal var attaching by mutableStateOf(false)
    internal var page by mutableStateOf(Page.Home)
    internal var shortcutFrom = Page.Home
    internal var focusSearch by mutableStateOf(false)
    var files by mutableStateOf(listFiles())
        private set
    var query by mutableStateOf("")
    var articleQuery by mutableStateOf("")
    var book by mutableStateOf<String?>(null)
        private set
    var archive by mutableStateOf<Archive?>(null)
        private set
    var passage by mutableStateOf<Passage?>(null)
        private set
    var fullGuide by mutableStateOf(false)
        private set

    fun openGuide(guide: Passage) {
        fullGuide = true
        passage = guide
    }
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    private val copies = SavedPassages(File(app.noBackupFilesDir, "saved-passages-v1"))
    var saved by mutableStateOf(runCatching { copies.read() }.getOrNull())
        private set

    fun bookmark(item: Passage) = load("Could not save this passage. Check storage and saved passage limit.",
        { copies.save(item) }) { saved = it }

    fun deleteBookmark(item: Passage) = load("Could not delete this passage.",
        { copies.deleteConfirmed(item) }) { saved = it }

    private fun listFiles() = root.listFiles().orEmpty().filter { it.extension.lowercase() in setOf("zim", "txt", "md") }.sortedBy { it.name }

    private fun <T> load(message: String, work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true; error = null
        viewModelScope.launch {
            try { done(withContext(Dispatchers.IO) { work() }) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = message }
            finally { busy = false }
        }
    }

    private fun displayName(uri: Uri): String {
        require(uri.scheme == "content")
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            require(it.moveToFirst()); it.getString(0)
        } ?: error("No filename")
        require(name.length in 1..180 && name.none { it == '/' || it == '\\' || it.isISOControl() })
        return name
    }

    private fun listLinks() = links.all.mapNotNull { (key, value) ->
        (value as? String)?.let { LinkedBook(key.toUri(), it) }
    }.sortedBy { it.name }

    private fun reader(uri: Uri) = Archive {
        ParcelFileDescriptor.AutoCloseInputStream(requireNotNull(resolver.openFileDescriptor(uri, "r")))
    }

    fun link(uris: List<Uri>) = load("Couldn’t save links. Try a local .zim file.", {
        val failures = uris.distinct().count { uri ->
            try {
                val name = displayName(uri)
                require(name.endsWith(".zim", true))
                reader(uri) // Check header and seek support before retaining access.
                resolver.takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)
                links.edit { putString(uri.toString(), name) }
                false
            } catch (_: Exception) { true }
        }
        listLinks() to failures
    }) { (updated, failures) ->
        linked = updated; query = ""
        if (failures > 0) error = "Couldn’t link $failures file(s). Choose single .zim files on local storage, or use + to copy."
    }

    fun unlink(book: LinkedBook) = load("Couldn’t remove the link.", {
        require(book in linked)
        index(book.uri.toString()).remove()
        try { resolver.releasePersistableUriPermission(book.uri, FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* Already revoked. */ }
        links.edit { remove(book.uri.toString()) }
        listLinks()
    }) { linked = it }

    internal fun sources() = files.map { file ->
        if (file.extension.equals("zim", true)) ShelfSource(file.name, archive = { Archive(file) }, findBodies = index(file.name)::search)
        else importedText(file)
    } + linked.map { link -> ShelfSource(link.name, archive = { reader(link.uri) }, findBodies = index(link.uri.toString())::search) }

    internal fun open(hit: ShelfHit) = load("Couldn’t read this passage. Check file access and archive format.", hit.read) {
        fullGuide = false
        passage = it
    }

    private var currentIndex: ArticleIndex? = null
    internal var status by mutableStateOf(IndexStatus())
        private set
    internal var indexing by mutableStateOf<Int?>(null)
        private set
    @Volatile private var pauseRequested = false
    internal fun pauseIndex() { pauseRequested = true }

    internal fun updateIndex(remove: Boolean) {
        val selected = archive ?: return
        val target = currentIndex ?: return
        if (busy) return
        busy = true
        pauseRequested = false
        if (!remove) indexing = status.saved
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (remove) target.remove() else target.build(selected, { ensureActive() }, { pauseRequested }, { indexing = it })
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "Couldn’t update the index. Check storage space and access to the archive." }
            finally {
                finishIndex({ target.status(selected) }) { state ->
                    status = state; indexing = null; busy = false
                }
            }
        }
    }

    private fun openArchive(name: String, key: String, reader: () -> Archive) {
        val target = index(key)
        load("Can’t read this archive. Check its format, location and access.", {
            val source = reader().also { it.lookup("") }
            source to target.status(source)
        }) { (source, state) ->
            currentIndex = target; status = state
            book = name; archive = source; articleQuery = ""
        }
    }

    internal fun activeSource() = ShelfSource(requireNotNull(book), archive = requireNotNull(archive).let { source -> { source } },
        findBodies = requireNotNull(currentIndex)::search)

    fun open(link: LinkedBook) = openArchive(link.name, link.uri.toString()) { reader(link.uri) }

    internal var showDownloads by mutableStateOf(false)
    internal var transfer by mutableStateOf<FieldGuide?>(null)
        private set
    internal var stopping by mutableStateOf(false)
        private set
    internal val guideResults = mutableStateMapOf<FieldGuide, String>()
    private var guideJob: Job? = null

    internal fun stopGuides() {
        if (transfer == null) return
        stopping = true
        guideJob?.cancel()
    }

    internal fun downloadGuides(selected: Set<FieldGuide>) {
        if (busy) return
        val queue = fieldGuides.filter { g -> g in selected && files.none { it.name.equals(g.filename, true) } }
        if (queue.isEmpty()) return
        busy = true
        guideResults.clear()
        guideJob = viewModelScope.launch {
            try {
                for (guide in queue) {
                    ensureActive()
                    transfer = guide
                    guideResults[guide] = withContext(Dispatchers.IO) { downloadGuide(root, guide) { ensureActive() } }
                }
            } finally {
                // A stop may land between atomic publication and dispatch to the UI.
                withContext(NonCancellable) {
                    try { files = withContext(Dispatchers.IO) { listFiles() } }
                    finally { transfer = null; busy = false; stopping = false }
                }
            }
        }
    }

    internal var guidePack by mutableStateOf<GuidePack?>(null)
        private set

    internal fun reviewGuides(uris: List<Uri>) {
        if (uris.isEmpty() || guidePack != null) return
        load("Couldn’t preview these guides. Choose local text files.", {
            previewGuides(root, uris, ::displayName) { requireNotNull(resolver.openInputStream(it)) }
        }) { guidePack = it }
    }

    internal fun dismissGuides() { if (!busy) guidePack = null }

    internal fun importGuides() {
        val pack = guidePack ?: return
        if (pack.finished || pack.count == 0) return
        load("Couldn’t finish the import. Check available storage.", {
            pack.confirm(root) to listFiles()
        }) { (result, updated) ->
            files = updated
            guidePack = result
        }
    }

    fun addFile(uri: Uri) = load("Couldn’t add this file. Choose a new .zim (up to 4 GB), .txt or .md (up to 1 MB) with enough space for a copy.", {
        val name = displayName(uri)
        root.mkdirs()
        val file = File(root, name)
        require(file.canonicalFile.parentFile == root.canonicalFile && !file.exists())
        require(file.extension.lowercase() in setOf("zim", "txt", "md"))
        val zim = file.extension.equals("zim", true)
        val limit = minOf(root.usableSpace - 100000000, if (zim) 4000000000L else 1000000L)
        val tmp = File(root, "import.part")
        try {
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                tmp.outputStream().use { output ->
                    val buf = ByteArray(131072)
                    var count = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        count += n; require(count <= limit)
                        output.write(buf, 0, n)
                    }
                }
            }
            if (zim) Archive(tmp) else require(tmp.readBytes().decodeToString(throwOnInvalidSequence = true).isNotBlank())
            check(tmp.renameTo(file))
        } finally { tmp.delete() }
        listFiles()
    }) { files = it; query = "" }

    fun remove(file: File) = load("Could not remove this copy.", {
        require(file in files)
        if (file.extension.equals("zim", true)) index(file.name).remove()
        require(file.delete()); listFiles()
    }) { files = it }

    fun open(file: File) {
        if (file.extension.equals("zim", true)) {
            openArchive(file.name, file.name) { Archive(file) }
        } else load("Could not read this text file.", { file.readText() }) { openGuide(Passage(file.name, it)) }
    }

    fun article(item: Archive.Article) {
        val selected = archive ?: return
        val title = "${item.name} · $book"
        load("Could not read this article. Large, split and XZ clusters are not supported.", {
            selected.read(item).also { require(it.isNotBlank()) }
        }) { fullGuide = false; passage = Passage(title, it) }
    }

    fun showIndex(search: Boolean) {
        passage = null; archive = null; book = null
        query = ""; focusSearch = search
    }

    fun close() {
        if (passage != null) passage = null else { archive = null; book = null }
    }
}
