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

data class Note(val id: Long, val text: String)

private class Store(app: Application) : SQLiteOpenHelper(app, "notebook.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw SQLiteException("Unsupported notebook version")
    }

    fun read(): List<Note> = readableDatabase.rawQuery(
        "SELECT id, body FROM notes ORDER BY id DESC", null
    ).use { rows ->
        buildList { while (rows.moveToNext()) add(Note(rows.getLong(0), rows.getString(1))) }
    }

    fun add(body: String): Note {
        val values = ContentValues().apply { put("body", body) }
        return Note(writableDatabase.insertOrThrow("notes", null, values), body)
    }

    fun remove(id: Long) {
        if (writableDatabase.delete("notes", "id = ?", arrayOf(id.toString())) != 1) {
            throw SQLiteException("Missing note")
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
    var draft by mutableStateOf<String?>(null)
    var selected by mutableStateOf<Note?>(null)

    init { load() }

    fun load() = change(store::read) { notes = it }

    fun save() {
        val body = draft ?: return
        insert(body) { draft = null }
    }

    private fun insert(body: String, saved: () -> Unit) {
        val current = notes ?: return
        if (!canSave(body) || current.size >= 100) return
        change({ store.add(body) }) {
            notes = listOf(it) + current
            query = ""
            saved()
        }
    }

    internal var transfer by mutableStateOf<NoteTransferStep?>(null)
        private set

    internal fun startTransfer() {
        if (busy || transfer != null || draft != null) return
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
        change({ store.remove(note.id) }) {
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
