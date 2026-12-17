package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
        val current = notes ?: return
        if (!canSave(body) || current.size >= 100) return
        change({ store.add(body) }) {
            notes = listOf(it) + current
            query = ""
            draft = null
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
