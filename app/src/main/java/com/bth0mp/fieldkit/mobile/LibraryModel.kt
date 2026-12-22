package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.ParcelFileDescriptor
import android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
import android.provider.OpenableColumns
import android.provider.DocumentsContract as Docs
import androidx.compose.runtime.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.File

data class LinkedBook(val uri: Uri, val name: String, val folder: String? = null, val reason: String? = null)

internal data class CopyProgress(val copied: Long, val total: Long?)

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
    // Declared before init, which may already drop folder entries.
    internal val preparation = PreparationQueue(app.noBackupFilesDir)
    private val resolver = app.contentResolver
    private val links = app.getSharedPreferences("linked-zims", 0)
    var linked by mutableStateOf(listLinks())
        private set
    internal val scans = ScanSession(app, viewModelScope)
    internal val pdf = PdfReaderState(app, viewModelScope)
    // Declared before downloads, which report each new copy to it.
    internal val pdfText = PdfTextPrep(app, viewModelScope)
    internal val downloads = GuideDownloads(app, viewModelScope) { pdfText.start() }
    internal val home = HomeComposer()
    internal val comparison = PassageComparison()
    internal val recovery = DraftRecovery(home, DraftFile(File(app.noBackupFilesDir, DRAFTS_FILE)), viewModelScope)
        .apply { load() }
    internal var attaching by mutableStateOf(false)
    internal var page by mutableStateOf(Page.Home)
    internal var shortcutFrom = Page.Home
    internal var focusSearch by mutableStateOf(false)
    var files by mutableStateOf(listFiles())
        private set
    internal val shelfPages = ShelfPages()
    internal val archivePages = ShelfPages()
    var query by mutableStateOf("")
    internal var searchFiles by mutableStateOf<Set<String>?>(null)
    var articleQuery by mutableStateOf("")
    internal var titlesOnly by mutableStateOf(false)
    internal var titlePosition by mutableStateOf(TitlePosition())
    var book by mutableStateOf<String?>(null)
        private set
    var archive by mutableStateOf<Archive?>(null)
        private set
    internal var reading by mutableStateOf<ArticlePage?>(null)
        private set
    private var preview by mutableStateOf<Passage?>(null)
    val passage: Passage? get() = reading?.document ?: preview
    // Kept here because another tab removes the reader from the screen. A newly opened guide starts at the top.
    // Numbers only: a list state would hold on to the closed screen.
    internal var guideRow = 0
    internal var guideOffset = 0
    var fullGuide by mutableStateOf(false)
        private set

    fun openGuide(guide: Passage) {
        fullGuide = true
        reading = null
        guideRow = 0; guideOffset = 0
        preview = guide
    }
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    private val copies = SavedPassages(File(app.noBackupFilesDir, "saved-passages-v1"))
    private val opened = runCatching { copies.read() }
    var saved by mutableStateOf(opened.getOrNull())
        private set
    // The list exists and cannot be read. It stays where it is until the user starts a new one:
    // a later build may be able to read it.
    var savedDamaged by mutableStateOf(opened.exceptionOrNull()?.isDamage() == true)
        private set
    var savedNotice by mutableStateOf("")
        private set

    fun startNewSavedList() {
        if (!savedDamaged) return
        load("Could not start a new list. Check storage.", { copies.readOrSetAside() }) { (items, kept) ->
            saved = items
            savedDamaged = false
            savedNotice = if (kept == null) "" else
                "The unreadable list was kept on this phone as ${kept.name}. A new list has been started."
        }
    }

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
            catch (e: ArchiveRefusal) { error = e.reason }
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

    // A format refusal of this file, found before a copy or when a folder is listed. Other read errors are left to later steps.
    private fun refusal(uri: Uri): ArchiveRefusal? = try { reader(uri); null } catch (e: ArchiveRefusal) { e.takeIf { !it.partial } } catch (_: Exception) { null }

    private val trees = app.getSharedPreferences("zim-folders", 0)
    private val children = app.getSharedPreferences("zim-folder-entries", 0)
    internal var folders by mutableStateOf(emptyList<ZimFolder>())
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) { removeLeftoverImports(root) }
        if (trees.all.isNotEmpty()) refreshFolders()
    }

    private fun updateChildren(tree: Uri, visible: Set<String>, truncated: Boolean = false) {
        val key = tree.toString()
        val previous = children.getStringSet(key, emptySet()).orEmpty()
        val current = trackedZims(previous, visible, truncated)
        for (old in previous - current) {
            index(old).remove()
            preparation.forgetRemoved("link:$old")
        }
        children.edit { if (current.isEmpty()) remove(key) else putStringSet(key, current) }
    }

    private fun scanFolders() = trees.all.map { (key, label) ->
        val tree = key.toUri()
        val name = label.toString()
        try {
            val folder = resolver.readZimFolder(tree, name)
            updateChildren(tree, folder.books.map { it.uri.toString() }.toSet(), folder.truncated)
            folder.copy(books = folder.books.map { it.copy(reason = refusal(it.uri)?.reason) })
        } catch (_: Exception) {
            // Keep the grant and index for a temporarily disconnected card, but never serve stale hits.
            ZimFolder(tree, name, emptyList(), unavailable = true)
        }
    }.sortedBy { it.name.lowercase() }

    private fun showFolders(updated: List<ZimFolder>) {
        folders = updated
        linked = listLinks() + folders.flatMap { it.books }
    }

    internal fun refreshFolders() = load("Couldn’t refresh folders.", ::scanFolders, ::showFolders)

    internal fun linkFolder(tree: Uri) {
        // A restored picker may deliver its result during the initial scan.
        viewModelScope.launch {
            snapshotFlow { busy }.first { !it }
            saveFolder(tree)
        }
    }

    private fun saveFolder(tree: Uri) = load("Choose a local folder that allows persistent read access.", {
        require(tree.scheme == "content" && Docs.isTreeUri(tree))
        val name = displayName(Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree)))
        resolver.takePersistableUriPermission(tree, FLAG_GRANT_READ_URI_PERMISSION)
        trees.edit { putString(tree.toString(), name) }
        scanFolders()
    }) { showFolders(it); query = "" }

    internal fun unlinkFolder(folder: ZimFolder) = load("Couldn’t unlink folder. Refresh and try again.", {
        require(trees.contains(folder.tree.toString()))
        updateChildren(folder.tree, emptySet())
        try { resolver.releasePersistableUriPermission(folder.tree, FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* Already revoked. */ }
        trees.edit { remove(folder.tree.toString()) }
        TitleTerms.clear()
        scanFolders()
    }, ::showFolders)

    fun unlink(book: LinkedBook) = load("Couldn’t remove the link.", {
        require(book.folder == null && book in linked)
        index(book.uri.toString()).remove()
        preparation.forgetRemoved("link:${book.uri}")
        try { resolver.releasePersistableUriPermission(book.uri, FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* Already revoked. */ }
        links.edit { remove(book.uri.toString()) }
        TitleTerms.clear()
        listLinks()
    }) { linked = it + folders.flatMap { folder -> folder.books } }

    internal fun sources() = files.map { file ->
        if (file.extension.equals("zim", true)) index(file.name).let {
            ShelfSource(file.name, archive = { Archive(file) }, findBodies = it::search, phrase = it::phrase)
        } else importedText(file)
    } + linked.map { link ->
        val search = index(link.uri.toString())
        ShelfSource(link.name, archive = { reader(link.uri) }, findBodies = search::search,
            identity = "link:${link.uri}", phrase = search::phrase)
    }

    internal fun open(hit: ShelfHit) = load("Couldn’t read this passage. Check file access and archive format.", hit.read) {
        fullGuide = false
        reading = null
        guideRow = 0; guideOffset = 0
        preview = it
    }

    private var currentIndex: ArticleIndex? = null
    internal var status by mutableStateOf(IndexStatus())
        private set
    internal var indexing by mutableStateOf<IndexProgress?>(null)
        private set
    @Volatile private var pauseRequested = false
    internal fun pauseIndex() { pauseRequested = true }

    // Set when leaving the app paused an index build. The next visit shows it once. Nothing restarts by itself.
    internal var leftIndex by mutableStateOf<String?>(null)
        private set
    internal val canResumeIndex get() = !busy && archive != null && status.stage == IndexStage.Paused

    // The app left the screen. An index build or guide download runs only in the visible app. A pause the user asked for is not reported.
    internal fun pauseForLeaving() {
        if (indexing != null && !pauseRequested) leftIndex = book
        pauseIndex()
        downloads.pauseForLeaving()
        pdfText.pause()
    }

    internal fun resumeLeftIndex() {
        if (leftIndex == null || !canResumeIndex) return
        leftIndex = null
        updateIndex(false)
    }

    internal fun dismissLeftIndex() { leftIndex = null }

    internal val kitConversation = KitConversation()
    private var reviewedStamp: String? = null

    internal fun updateIndex(remove: Boolean) {
        val selected = archive ?: return
        val target = currentIndex ?: return
        if (busy) return
        busy = true
        archivePages.reset()
        shelfPages.reset()
        pauseRequested = false
        val startEntry = status.entry
        val startedAt = System.nanoTime()
        if (!remove) indexing = indexProgress(status.saved, startEntry, startEntry, selected.entryCount, 0)
        val identity = currentIdentity
        val expected = reviewedStamp
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (remove) target.remove() else {
                        val stamp = selected.stamp()
                        check(stamp == expected)
                        preparation.index(identity, stamp)
                        target.build(selected, { ensureActive() }, { pauseRequested }, { coverage ->
                            indexing = indexProgress(coverage.count, coverage.nextEntry, startEntry, selected.entryCount,
                                System.nanoTime() - startedAt)
                        }, stamp)
                    }
                    if (remove || target.status(selected).stage == IndexStage.Ready) preparation.forgetIndex(identity)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: ArchiveRefusal) { error = e.reason }
            catch (_: Exception) { error = "Index paused. Free storage or restore access and reopen the file. For a changed edition discard old progress in Library or My kits, then approve again." }
            finally {
                finishIndex({ target.status(selected) }) { state ->
                    status = state; indexing = null; busy = false
                    // Nothing to resume when the build ended another way while the app was away.
                    if (state.stage != IndexStage.Paused) leftIndex = null
                }
            }
        }
    }

    private var currentIdentity = ""
    private fun openArchive(name: String, key: String, identity: String, reader: () -> Archive) {
        val target = index(key)
        load("Can’t read this archive. Check its format, location and access.", {
            val source = reader()
            Triple(source, target.status(source), source.stamp())
        }) { (source, state, stamp) ->
            reviewedStamp = stamp
            currentIndex = target; status = state
            currentIdentity = identity
            book = name; archive = source; articleQuery = ""
            titlePosition = TitlePosition(); titlesOnly = false
        }
    }

    internal fun activeSource() = ShelfSource(requireNotNull(book), archive = requireNotNull(archive).let { source -> { source } },
        findBodies = requireNotNull(currentIndex)::search, identity = currentIdentity, phrase = requireNotNull(currentIndex)::phrase)

    fun open(link: LinkedBook) = openArchive(link.name, link.uri.toString(), "link:${link.uri}") { reader(link.uri) }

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

    internal var copying by mutableStateOf<CopyProgress?>(null)
        private set
    // A flag, not a job cancel: only the copy stops, within one buffer. Leaving the screen does not stop it, as before.
    @Volatile private var importCancelled = false
    private var importing = false

    fun cancelImport() { importCancelled = true }

    // Copy progress is Compose state. The copy runs on Dispatchers.IO, so each change goes to the main thread.
    private fun showCopy(progress: CopyProgress?) { viewModelScope.launch(Dispatchers.Main.immediate) { copying = progress } }

    fun addFile(uri: Uri) {
        if (busy) {
            error = busyImportText(importing)
            return
        }
        busy = true; importing = true; error = null; importCancelled = false
        viewModelScope.launch {
            try {
                val updated = withContext(Dispatchers.IO + NonCancellable) {
                    val name = displayName(uri)
                    if (name.endsWith(".zim", true)) refusal(uri)?.let { throw it }
                    val total = sizeOf(uri)
                    publishGuide(root, name) { tmp ->
                        val zim = name.endsWith(".zim", true)
                        val limit = minOf(root.usableSpace - 100000000, if (zim) 4000000000L else 1000000L)
                        // Only a step whose text changes is sent, so a large copy does not post every megabyte.
                        var shown = ""
                        val report = { copied: Long ->
                            importProgressText(copied, total).let { text ->
                                if (text != shown) { shown = text; showCopy(CopyProgress(copied, total)) }
                            }
                        }
                        report(0)
                        requireNotNull(resolver.openInputStream(uri)).use { input ->
                            tmp.outputStream().use { output ->
                                copyImport(input, output, limit, { if (importCancelled) throw CancellationException() }, report)
                            }
                        }
                        showCopy(null)
                        if (zim) Archive(tmp) else require(tmp.readBytes().decodeToString(throwOnInvalidSequence = true).isNotBlank())
                    }
                    listFiles()
                }
                files = updated; query = ""
            } catch (e: CancellationException) {
                error = "Import cancelled."
                throw e
            } catch (e: ArchiveRefusal) {
                error = e.reason
            } catch (_: Exception) {
                error = "Couldn’t add this file. Choose a new .zim (up to 4 GB), .txt or .md (up to 1 MB) with enough space for a copy."
            } finally { busy = false; importing = false; copying = null }
        }
    }

    private fun sizeOf(uri: Uri): Long? = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
    }.getOrNull()?.takeIf { it >= 0 }

    fun remove(file: File) = load("Could not remove this copy.", {
        require(file in files)
        val zim = file.extension.equals("zim", true)
        if (zim) index(file.name).remove()
        require(file.delete())
        if (zim) preparation.forgetRemoved("copy:${file.name}")
        // Title words kept for Ask library belong to the files that were present.
        TitleTerms.clear()
        listFiles()
    }) { files = it }

    fun open(file: File) {
        if (file.extension.equals("zim", true)) {
            openArchive(file.name, file.name, "copy:${file.name}") { Archive(file) }
        } else load("Could not read this text file.", {
            val source = importedText(file)
            source.document(file.name, requireNotNull(source.text).invoke())
        }, ::openGuide)
    }

    internal fun article(item: Archive.Article, position: TitlePosition) {
        val selected = archive ?: return
        val source = activeSource()
        val originalQuery = articleQuery
        val originalPosition = titlePosition
        val originalMode = titlesOnly
        load("Could not read this article. Check archive access, edition and cluster format.", {
            selected.reader(source, item, requireNotNull(position.edition))
        }) { result ->
            if (archive === selected && articleQuery == originalQuery &&
                titlePosition == originalPosition && titlesOnly == originalMode && passage == null) {
                titlePosition = position; fullGuide = false; reading = result
            }
        }
    }

    internal suspend fun follow(from: ArticlePage, target: String) {
        val selected = archive ?: return
        if (reading !== from || busy) return
        val source = activeSource()
        val result = withContext(Dispatchers.IO) {
            selected.follow(source, from, target) { ensureActive() }
        }
        if (archive === selected && reading === from && !busy) reading = result
    }

    fun showIndex(search: Boolean) {
        reading = null; preview = null; archive = null; book = null
        query = ""; focusSearch = search
    }

    fun close() {
        when {
            reading != null -> reading = reading?.previous
            preview != null -> preview = null
            else -> { archive = null; book = null }
        }
    }
}
