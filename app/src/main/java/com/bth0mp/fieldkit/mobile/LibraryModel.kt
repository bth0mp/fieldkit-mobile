package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.*
import androidx.lifecycle.*
import kotlinx.coroutines.*
import java.io.File

val guides = listOf(
    Passage("Save a guide for offline use", "Open Library and tap the plus sign. Select a plain text file, Markdown guide or Kiwix archive stored on your phone. Fieldkit saves a private copy.\n\nOpen the copy once before leaving coverage. Search for a familiar term and read a passage to check that the file works. A Kiwix search matches article titles, not every word in the archive."),
    Passage("Check an answer against a source", "Open a guide or article. Tap the question button below a passage, then ask a specific question about that text.\n\nCompare names, dates and units in the reply with the original passage. A language model can invent details even when given a source.")
)

class LibraryModel(app: Application) : AndroidViewModel(app) {
    private val root = File(app.noBackupFilesDir, "library")
    internal var page by mutableStateOf(Page.Home)
    internal var shortcutFrom = Page.Home
    internal var focusSearch by mutableStateOf(false)
    var files by mutableStateOf(listFiles())
        private set
    var query by mutableStateOf("")
    var articleQuery by mutableStateOf("")
    var book by mutableStateOf<File?>(null)
        private set
    var archive by mutableStateOf<Archive?>(null)
        private set
    var passage by mutableStateOf<Passage?>(null)
    var error by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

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

    fun addFile(uri: Uri) = load("Couldn’t add this file. Choose a new .zim (up to 4 GB), .txt or .md (up to 1 MB) with enough space for a copy.", {
        val resolver = getApplication<Application>().contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            require(it.moveToFirst()); it.getString(0)
        } ?: error("No filename")
        require(name.length in 1..180 && name.none { it == '/' || it == '\\' || it.isISOControl() })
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
        require(file in files && file.delete()); listFiles()
    }) { files = it }

    fun open(file: File) {
        if (file.extension.equals("zim", true)) {
            load("This archive cannot be indexed. Try a single modern Kiwix text archive.", {
                Archive(file).also { it.lookup("") }
            }) { book = file; archive = it; articleQuery = "" }
        } else load("Could not read this text file.", { file.readText() }) { passage = Passage(file.name, it) }
    }

    fun article(item: Archive.Article) {
        val selected = archive ?: return
        val title = "${item.name} · ${book?.name}"
        load("Could not read this article. Large, split and XZ clusters are not supported.", {
            selected.read(item).also { require(it.isNotBlank()) }
        }) { passage = Passage(title, it) }
    }

    fun showIndex(search: Boolean) {
        passage = null; archive = null; book = null
        query = ""; focusSearch = search
    }

    fun close() {
        if (passage != null) passage = null else { archive = null; book = null }
    }
}