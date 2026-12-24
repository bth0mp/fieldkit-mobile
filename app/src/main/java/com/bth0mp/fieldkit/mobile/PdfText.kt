package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.os.Build
import androidx.compose.runtime.*
import java.io.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// The text of each PDF page, saved beside the private copy so Library search and Ask library can read it.
// It is made from the copy on this phone, is never a source by itself, and goes when the copy is removed.
internal const val PDF_TEXT_FILE = "text"
internal const val PDF_TEXT_STAGING = ".text-incoming"
// About 8 MB of text. Longer than any guide in the list by far.
internal const val PDF_TEXT_TOTAL = 8_000_000
// Even an empty page takes a record and an entry in a search snapshot.
private const val PDF_TEXT_PAGES = 100_000
private const val PDF_TEXT_FORMAT = 0x464b5432

internal val PdfBook.textFile get() = File(file.path + ".$PDF_TEXT_FILE")

internal data class PdfPageText(val width: Int, val height: Int, val text: String, val unread: Boolean = false)
internal class PdfTextBatch(val count: Int, val pages: List<PdfPageText>)
internal data class PdfTextState(val pages: Int, val withText: Int, val unread: Int = 0)

internal class PdfTextStore(private val dir: File) {
    // Listing discards each record. Search keeps one bounded snapshot, never reopening a path
    // that could have been replaced between validation and the first result.
    private fun verify(book: PdfBook, snapshot: MutableList<PdfPageText>? = null): PdfTextState =
        DataInputStream(book.textFile.inputStream().buffered()).use { input ->
            check(input.readInt() == PDF_TEXT_FORMAT && book.file.isFile && input.readLong() == book.file.length())
            val state = PdfTextState(input.readInt(), input.readInt(), input.readInt())
            check(state.pages in 1..PDF_TEXT_PAGES && state.withText in 0..state.pages && state.unread in 0..state.pages)
            // A page cut short can count as both readable and unread. Only the totals are stored.
            check(state.unread == 0 || state.withText > 0)
            var total = 0
            var withText = 0
            repeat(state.pages) {
                val page = PdfPageText(input.readInt(), input.readInt(), input.readUTF())
                check(page.width > 0 && page.height > 0 && page.text.length <= PDF_TEXT)
                total += page.text.length
                check(total <= PDF_TEXT_TOTAL)
                if (page.text.isNotBlank()) withText++
                snapshot?.add(page)
            }
            check(withText == state.withText && input.read() == -1)
            state
        }

    // Null when there is no text for this copy yet, or it cannot be used and has to be made again.
    fun state(book: PdfBook): PdfTextState? = try { verify(book) }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    fun save(book: PdfBook, pages: List<PdfPageText>) = changingPdfText {
        // The copy may have been removed while its text was being read.
        if (book.file.isFile) write(book, pages)
    }

    private fun write(book: PdfBook, pages: List<PdfPageText>) {
        val staging = File(dir, PDF_TEXT_STAGING)
        try {
            FileOutputStream(staging).use { file ->
                val out = DataOutputStream(file.buffered())
                out.writeInt(PDF_TEXT_FORMAT)
                out.writeLong(book.file.length())
                out.writeInt(pages.size)
                out.writeInt(pages.count { it.text.isNotBlank() })
                out.writeInt(pages.count { it.unread })
                for (page in pages) {
                    out.writeInt(page.width); out.writeInt(page.height); out.writeUTF(page.text)
                }
                out.flush()
                file.fd.sync()
            }
            val target = book.textFile
            check(!target.exists() || target.delete())
            check(staging.renameTo(target))
        } finally { staging.delete() }
    }

    fun read(book: PdfBook, wanted: (String) -> Boolean = { true }, each: (Passage) -> Unit) {
        val pages = mutableListOf<PdfPageText>()
        verify(book, pages)
        pages.forEachIndexed { index, page ->
            if (wanted(page.text)) pdfDocument(book, index + 1, pages.size, page)?.let(each)
        }
    }
}

internal fun PdfTextStore.source(book: PdfBook, unread: Int = 0) =
    ShelfSource(book.label, identity = "pdf:${book.file.name}", pages = { wanted, each -> read(book, wanted, each) }, unread = unread)

internal fun DataInputStream.pdfTexts(range: IntRange): List<PdfPageText> {
    val size = readInt().also { require(it == range.count()) }
    return List(size) {
        val page = PdfPageText(readInt(), readInt(), readUTF().also { require(it.length <= PDF_TEXT) }, readBoolean())
        // pdfText stops there, or one short of half a surrogate pair. The rest of the page is not searched.
        if (page.text.length >= PDF_TEXT - 1) page.copy(unread = true) else page
    }
}

// Which private copies can be searched, and the one that is being read. LibraryModel holds one instance.
// The files beside the copies are the record, so nothing else is stored.
internal class PdfTextPrep(
    private val shelf: PdfShelf,
    private val store: PdfTextStore,
    private val scope: CoroutineScope,
    val supported: Boolean,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val request: suspend (PdfBook, Int) -> PdfTextBatch
) {
    constructor(app: Context, scope: CoroutineScope, dir: File = File(app.noBackupFilesDir, "pdf-v1")) : this(
        PdfShelf(dir), PdfTextStore(dir), scope, Build.VERSION.SDK_INT >= 35,
        request = { book, page -> requestPdfText(app, book, page) })

    var states by mutableStateOf(emptyMap<PdfBook, PdfTextState?>())
        private set
    var current by mutableStateOf<PdfBook?>(null)
        private set
    var percent by mutableIntStateOf(0)
        private set
    // Copies whose text could not be read since the app started. Prepare tries them again.
    var failed by mutableStateOf(emptySet<PdfBook>())
        private set
    private var job: Job? = null
    // A copy arrived while the last look at the shelf may already have been under way.
    private var again = false
    private val looking = Mutex()

    val sources by derivedStateOf {
        states.mapNotNull { (book, state) -> if (state == null || state.withText == 0) null else store.source(book, state.unread) }
    }
    val waiting by derivedStateOf { if (supported) states.filterValues { it == null }.keys.toList() else emptyList() }
    // Copies that a search leaves out although they may hold text. On older versions of Android that is all of them.
    val unsearched by derivedStateOf { if (supported) waiting.size else states.size }
    // Pictures of pages, with no text to find.
    val scans by derivedStateOf { states.values.count { it != null && it.withText == 0 } }

    val unread by derivedStateOf { states.values.sumOf { it?.unread ?: 0 } }

    init { refresh() }

    fun refresh() = scope.launch { look() }

    // One look at a time, so an older one never replaces what a newer one found.
    private suspend fun look(changed: PdfBook? = null) = looking.withLock {
        // A refresh checks everything. Between batches of books, check only the replacement
        // and new arrivals, not every page of every book already checked in this run.
        val known = states
        val seen = try {
            withContext(io) {
                shelf.books().associateWith { book ->
                    ensureActive()
                    if (changed != null && book != changed && book in known) known[book] else store.state(book)
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return@withLock }
        states = seen
        failed = failed intersect seen.keys
    }

    // Reads every copy that has no text yet, including copies added while it runs.
    fun start(): Job? {
        if (!supported) return null
        val previous = job
        if (previous?.isActive == true) { again = true; return null }
        failed = emptySet()
        return scope.launch(start = CoroutineStart.LAZY) {
            // A paused run may still be closing its file.
            previous?.join()
            try {
                var changed: PdfBook? = null
                while (true) {
                    again = false
                    look(changed)
                    // A replacement that still cannot be read must wait for a manual retry.
                    if (changed != null && changed in states && states[changed] == null) failed = failed + changed
                    val book = states.entries.firstOrNull { it.value == null && it.key !in failed }?.key
                    if (book == null) { if (again) continue else break }
                    changed = book
                    percent = 0
                    current = book
                    try { withContext(io) { store.save(book, pages(book)) } }
                    catch (e: TimeoutCancellationException) { currentCoroutineContext().ensureActive(); failed = failed + book }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = failed + book }
                    catch (_: OutOfMemoryError) { failed = failed + book }
                }
            } finally { current = null }
        }.also { job = it; it.start() }
    }

    private suspend fun pages(book: PdfBook): List<PdfPageText> {
        val pages = mutableListOf<PdfPageText>()
        var total = 0
        do {
            currentCoroutineContext().ensureActive()
            val batch = request(book, pages.size + 1)
            check(batch.count in 1..PDF_TEXT_PAGES && batch.pages.isNotEmpty() && batch.pages.size <= batch.count - pages.size)
            pages += batch.pages
            total += batch.pages.sumOf { it.text.length }
            check(total <= PDF_TEXT_TOTAL)
            percent = pages.size * 100 / batch.count
        } while (pages.size < batch.count)
        // Not a scan: the reader failed on a page that may be the one with text, and may not next time.
        check(pages.none { it.unread } || pages.any { it.text.isNotBlank() })
        return pages
    }

    // The copy being read starts again next time. Finished copies are kept.
    fun pause() { job?.cancel() }
}
