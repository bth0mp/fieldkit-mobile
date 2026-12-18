package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Note(val id: Long, val text: String, val revision: Long = 0, val pinned: Boolean = false)

private class Store(app: Application) : SQLiteOpenHelper(app, "notebook.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL)")
        addHistory(db)
        addPins(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion !in 1..2 || newVersion != 3) throw SQLiteException("Unsupported notebook version")
        if (oldVersion == 1) addHistory(db)
        addPins(db)
    }

    private fun addPins(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
    }

    private fun addHistory(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE notes ADD COLUMN revision INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE notes ADD COLUMN previous TEXT")
    }

    fun read(): List<Note> = readableDatabase.rawQuery(
        "SELECT id, body, revision, pinned FROM notes ORDER BY id DESC", null
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) add(Note(rows.getLong(0), rows.getString(1), rows.getLong(2), rows.getInt(3) == 1))
        }
    }

    private val current = "id = ? AND revision = ? AND pinned = ?"
    private fun Note.keys() = arrayOf(id.toString(), revision.toString(), if (pinned) "1" else "0")

    fun previous(note: Note): String? = readableDatabase.rawQuery(
        "SELECT previous FROM notes WHERE $current", note.keys()
    ).use { if (it.moveToFirst()) it.getString(0) else null }

    fun togglePin(note: Note): Boolean = writableDatabase.compileStatement(
        "UPDATE notes SET pinned = 1 - pinned WHERE $current"
    ).use {
        it.bindAllArgsAsStrings(note.keys())
        it.executeUpdateDelete() == 1
    }

    // One statement rotates history and changes the body, or does neither.
    fun replace(note: Note, body: String): Boolean = writableDatabase.compileStatement(
        "UPDATE notes SET previous = body, body = ?, revision = revision + 1 WHERE $current"
    ).use {
        it.bindAllArgsAsStrings(arrayOf(body, *note.keys()))
        it.executeUpdateDelete() == 1
    }

    fun add(body: String): Note {
        val values = ContentValues().apply { put("body", body) }
        return Note(writableDatabase.insertOrThrow("notes", null, values), body)
    }

    fun remove(note: Note) {
        if (writableDatabase.delete("notes", current, note.keys()) != 1) {
            throw SQLiteException("Missing or changed note")
        }
    }
}

class NotebookModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    var notes by mutableStateOf<List<Note>?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var query by mutableStateOf("")
    var pinnedOnly by mutableStateOf(false)

    internal fun togglePin(note: Note) {
        if (selected != note || draft != null || transfer != null || previous != null) return
        change({ note.togglePin(store::togglePin) }) { saved ->
            if (saved == null) {
                error = "Note changed or missing. Reopen the app to refresh."
            } else {
                notes = notes?.map { if (it.id == saved.id) saved else it }
                selected = saved
            }
        }
    }

    internal var undoEdit by mutableStateOf<WritingEdit?>(null)
        private set
    private var body by mutableStateOf<String?>(null)
    var draft: String?
        get() = body
        set(value) {
            if (value != body) undoEdit = null
            body = value
        }

    internal fun applyWriting(edit: WritingEdit) {
        if (busy) return
        val updated = edit.applyTo(selected, draft)
        if (updated == null) {
            error = "Draft changed. Review it and try again."
            return
        }
        draft = updated
        undoEdit = edit
    }

    internal fun undoWriting() {
        if (busy) return
        draft = undoEdit?.undoFrom(selected, draft) ?: return
    }
    var selected by mutableStateOf<Note?>(null)
        private set

    internal fun select(note: Note?) {
        if (busy || draft != null || transfer != null || previous != null) return
        selected = note
    }

    internal fun edit(note: Note) {
        if (!busy && selected == note && transfer == null && previous == null && draft == null) draft = note.text
    }

    init { load() }

    fun load() = change(store::read) { notes = it }

    internal var previous by mutableStateOf<String?>(null)
        private set

    fun save() {
        val body = draft ?: return
        val note = selected
        if (note == null) insert(body) { draft = null } else update(note, body)
    }

    internal fun previewPrevious() {
        val note = selected ?: return
        if (note.revision == 0L || draft != null || transfer != null) return
        change({ store.previous(note) }) { body ->
            if (body == null || !canSave(body)) error = "Previous version unavailable. Reopen the app to refresh."
            else previous = body
        }
    }

    internal fun cancelPreview() { if (!busy) previous = null }

    internal fun restore() {
        update(selected ?: return, previous ?: return)
    }

    private fun update(note: Note, body: String) {
        if (body == note.text || !canSave(body)) return
        change({ note.revise(body) { _, _, text -> store.replace(note, text) } }) { saved ->
            if (saved == null) {
                error = "Note changed or missing. Nothing saved. Copy any draft before reopening the app."
            } else {
                notes = notes?.map { if (it.id == note.id) saved else it }
                selected = saved
                draft = null
                previous = null
            }
        }
    }

    private fun insert(body: String, saved: () -> Unit) {
        val current = notes ?: return
        if (!canSave(body) || current.size >= 100) return
        change({ store.add(body) }) {
            notes = listOf(it) + current
            query = ""
            pinnedOnly = false
            saved()
        }
    }

    internal var transfer by mutableStateOf<NoteTransferStep?>(null)
        private set

    internal fun startTransfer() {
        if (busy || transfer != null || draft != null || previous != null) return
        val note = selected
        transfer = when {
            note != null -> NoteTransferStep.Export(note)
            (notes?.size ?: 100) < 100 -> NoteTransferStep.Import
            else -> null
        }
    }

    internal fun cancelTransfer() { if (!busy) transfer = null }

    internal fun openTransfer(uri: Uri?) {
        if (transfer != NoteTransferStep.Import || busy) return
        transfer = uri?.let { NoteTransferStep.Unlock(it) }
    }

    internal fun submitPassword(password: CharArray, confirmation: CharArray) {
        val step = transfer
        val allowed = !busy && (step is NoteTransferStep.Unlock ||
            step is NoteTransferStep.Export && NoteTransfer.confirmed(password, confirmation))
        confirmation.fill('\u0000')
        if (!allowed) {
            password.fill('\u0000')
            return
        }
        runTransfer(password) {
            when (step) {
                is NoteTransferStep.Export -> NoteTransferStep.Destination(NoteTransfer.encrypt(step.note.text, password))
                is NoteTransferStep.Unlock -> {
                    require(step.uri.scheme == "content")
                    val resolver = getApplication<Application>().contentResolver
                    checkNotNull(resolver.openInputStream(step.uri)).use {
                        NoteTransferStep.Review(NoteTransfer.decrypt(it, password))
                    }
                }
                else -> error("Invalid transfer step")
            }
        }
    }

    internal fun writeTransfer(uri: Uri?) {
        val step = transfer as? NoteTransferStep.Destination ?: return
        if (busy) return
        if (uri == null) return cancelTransfer()
        runTransfer {
            require(uri.scheme == "content")
            val resolver = getApplication<Application>().contentResolver
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(step.bytes) }
            NoteTransferStep.Exported
        }
    }

    internal fun saveReviewedNote() {
        val review = transfer as? NoteTransferStep.Review ?: return
        insert(review.body) { transfer = null }
    }

    private fun runTransfer(password: CharArray? = null, work: () -> NoteTransferStep) {
        busy = true
        viewModelScope.launch {
            try {
                transfer = withContext(Dispatchers.IO) { work() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = if (transfer is NoteTransferStep.Unlock) {
                    "Could not open this note. Check the password and file."
                } else "Could not export this note. Check the destination and try again."
                if (transfer !is NoteTransferStep.Unlock) transfer = null
            } finally {
                password?.fill('\u0000')
                busy = false
            }
        }
    }

    fun delete() {
        val note = selected ?: return
        if (previous != null || draft != null || transfer != null) return
        change({ store.remove(note) }) {
            notes = notes?.filterNot { it.id == note.id }
            selected = null
            if (notes.isNullOrEmpty()) query = ""
        }
    }

    fun dismissError() { error = null }

    private fun <T> change(operation: () -> T, success: (T) -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                success(withContext(Dispatchers.IO) { operation() })
            } catch (_: SQLiteException) {
                error = "Could not access your notebook. Check free space and try again."
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() { store.close() }
}
