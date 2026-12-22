package com.bth0mp.fieldkit.mobile

import android.app.Application
import android.content.ContentValues
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import androidx.compose.runtime.*
import androidx.core.database.sqlite.transaction
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class Note(val id: Long, val text: String, val revision: Long = 0, val pinned: Boolean = false)

internal const val NOTE_LIMIT = 100
private const val NOTEBOOK_FILE = "notebook.db"
private const val UNAVAILABLE_MESSAGE = "Could not access your notebook. Check free space and try again."

// A corrupt file is kept and reported. A file from a newer app is refused and left unchanged.
// Anything else is shown as unavailable, so Retry can try again.
internal enum class NotebookProblem { Damaged, Newer, Unavailable }

internal class NewerNotebook : SQLiteException("Notebook was saved by a newer version of the app")

internal fun notebookProblem(error: Throwable): NotebookProblem = when (error) {
    is NewerNotebook -> NotebookProblem.Newer
    is SQLiteDatabaseCorruptException -> NotebookProblem.Damaged
    else -> NotebookProblem.Unavailable
}

internal fun roomFor(current: Int, incoming: Int) = incoming in 1..(NOTE_LIMIT - current)

internal const val NOTES_UNAVAILABLE = "Notes unavailable"

// Home, Library and Maps say this while the notebook cannot be opened. They never show zero for it.
internal fun notesCountLabel(count: Int?) = when (count) {
    null -> NOTES_UNAVAILABLE
    1 -> "1 note"
    else -> "$count notes"
}

internal fun notesToolHint(notes: List<Note>?, matches: Int) = when {
    notes == null -> NOTES_UNAVAILABLE
    matches == 0 -> "Write or paste text"
    else -> "$matches saved"
}

internal fun notesHint(notes: List<Note>?): String? = when {
    notes == null -> "$NOTES_UNAVAILABLE."
    notes.isEmpty() -> "Save a note in Notes first."
    else -> null
}

// Chats, Ask library and the source dialogs use notes as sources. While the notebook is closed those sources are
// left out, and the screen says so. `wanted` is false where notes are not used anyway, as in a project.
internal fun noteSourcesNotice(notes: List<Note>?, wanted: Boolean): String? =
    if (wanted && notes == null) "$NOTES_UNAVAILABLE. Sources from notes are left out until the notebook opens." else null

// Maps: a place links up to 100 notes. With the notebook closed a linked note cannot be shown, so neither Link
// nor Unlink acts.
internal fun canChangeNoteLink(ready: Boolean, notes: List<Note>?, linked: Boolean, count: Int) =
    ready && notes != null && (linked || count < 100)

// On stop, an unsaved change is written only while draft recovery is on: drafts stay in memory otherwise.
// It is written over no draft, or over the draft the app itself wrote for this edit. A draft the user kept
// is never replaced, and an unchanged note is never written.
internal fun stopWritesDraft(recovery: Boolean, note: Note?, body: String?, saved: EditorDraft?, auto: EditorDraft?) =
    recovery && body != null && body != note?.text.orEmpty() && canSave(body) &&
        (saved == null || (saved == auto && saved.body != body))

// The draft that goes when its edit is saved or discarded: only the one the app wrote by itself.
internal fun autoDraftToDrop(checkpoint: EditorDraft?, auto: EditorDraft?): EditorDraft? = checkpoint?.takeIf { it == auto }

// Remembers across a restart which draft the app wrote by itself. A fingerprint, never the text.
internal fun EditorDraft.mark(): String = fingerprint("$noteId\u0000$revision\u0000$body")

internal fun automaticDraft(checkpoint: EditorDraft?, mark: String?): EditorDraft? =
    checkpoint?.takeIf { mark != null && it.mark() == mark }

// The database and its journal files move aside under one suffix. The journal files move first and the
// database last, so no journal is left beside a missing database. The list starts with the database. Nothing is deleted.
internal fun setAsideNotebook(database: File, move: (File, File) -> Unit = ::moveFile): List<File> {
    val listed = listOf("", "-wal", "-shm", "-journal").map { File(database.path + it) }.filter { it.exists() }
    return setAsideSet(listed.asReversed(), move).asReversed()
}

// Places and chats remember notes by id. A notebook started after damaged ones were set aside numbers its notes
// past theirs, so an old link never opens an unrelated new note.
// ponytail: a million ids per notebook, which one notebook of up to 100 notes does not reach.
internal fun noteIdFloor(database: File): Long =
    1_000_000L * database.parentFile?.list().orEmpty().count { it.startsWith(database.name + ".damaged") }

// Android's default handler deletes a corrupt file. This one only closes the handle and keeps every file.
private object KeepDamaged : DatabaseErrorHandler {
    override fun onCorruption(db: SQLiteDatabase) {
        if (db.isOpen) db.close()
    }
}

internal fun vaultSourceNotes(app: Application, offset: Int): List<Note> = Store(app).use { store ->
    store.readableDatabase.rawQuery(
        "SELECT id, body FROM notes ORDER BY id DESC LIMIT 21 OFFSET ?", arrayOf(offset.toString())
    ).use { rows ->
        buildList { while (rows.moveToNext()) add(Note(rows.getLong(0), rows.getString(1))) }
    }
}

private class Store(private val app: Application) : SQLiteOpenHelper(app, NOTEBOOK_FILE, null, 4, KeepDamaged) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL)")
        db.execSQL("INSERT INTO sqlite_sequence (name, seq) VALUES ('notes', ${noteIdFloor(app.getDatabasePath(NOTEBOOK_FILE))})")
        addHistory(db)
        addPins(db)
        addDraft(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion !in 1..3 || newVersion != 4) throw SQLiteException("Unsupported notebook version")
        if (oldVersion == 1) addHistory(db)
        if (oldVersion < 3) addPins(db)
        addDraft(db)
    }

    // Refuse without touching the file. Updating the app opens it again.
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw NewerNotebook()
    }

    private fun addDraft(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE editor (slot INTEGER PRIMARY KEY CHECK(slot = 1), note_id INTEGER, revision INTEGER NOT NULL, body TEXT NOT NULL)")
    }

    fun checkpoint(db: SQLiteDatabase = readableDatabase): EditorDraft? = db.rawQuery(
        "SELECT note_id, revision, body FROM editor WHERE slot = 1", null
    ).use {
        if (!it.moveToFirst()) null else EditorDraft(if (it.isNull(0)) null else it.getLong(0), it.getLong(1), it.getString(2))
    }

    fun writeCheckpoint(expected: EditorDraft?, next: EditorDraft?): Boolean {
        val db = writableDatabase
        return db.transaction {
            if (checkpoint(db) != expected) return@transaction false
            if (next?.noteId != null) {
                val matches = db.compileStatement("SELECT count(*) FROM notes WHERE id = ? AND revision = ?").use {
                    it.bindLong(1, next.noteId)
                    it.bindLong(2, next.revision)
                    it.simpleQueryForLong()
                }
                if (matches != 1L) return@transaction false
            }
            db.delete("editor", "slot = 1", null)
            if (next != null) db.insertOrThrow("editor", null, ContentValues().apply {
                put("slot", 1)
                put("note_id", next.noteId)
                put("revision", next.revision)
                put("body", next.body)
            })
            true
        }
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

    // One transaction around several writes: all of them are kept, or none. The writes inside open their own
    // transactions, which nest in this one.
    fun <T> inOneStep(work: () -> T): T = writableDatabase.transaction { work() }

    // One transaction: every note is added or none is.
    fun addAll(bodies: List<String>): List<Note> = writableDatabase.transaction {
        bodies.map { body -> Note(insertOrThrow("notes", null, ContentValues().apply { put("body", body) }), body) }
    }

    fun remove(note: Note) {
        val allowed = "$current AND NOT EXISTS (SELECT 1 FROM editor WHERE note_id = notes.id)"
        if (writableDatabase.delete("notes", allowed, note.keys()) != 1) {
            throw SQLiteException("Missing or changed note")
        }
    }
}

class NotebookModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    var notes by mutableStateOf<List<Note>?>(null)
        private set
    internal var problem by mutableStateOf<NotebookProblem?>(null)
        private set
    var kept by mutableStateOf<String?>(null)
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
            // The editor closed. An automatic draft still on file belongs to no open edit from here on.
            if (value == null && owner.own != null) owner = owner.editorClosed()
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

    internal var checkpoint by mutableStateOf<EditorDraft?>(null)
        private set

    // Which saved draft the app wrote by itself, and whether it belongs to the edit that is open (see DraftOwner).
    // The mark of an automatic draft survives a restart. A kept draft never has one. Compose state, because the
    // Leave editor dialog reads it.
    private val marks = app.getSharedPreferences("notebook", 0)
    private var owner by mutableStateOf(DraftOwner())
    internal fun isAutomatic(draft: EditorDraft?) = draft != null && draft == owner.auto
    internal fun isOwn(draft: EditorDraft?) = draft != null && draft == owner.own

    private fun rememberAuto(next: DraftOwner) {
        owner = next
        val auto = next.auto
        marks.edit().apply { if (auto == null) remove("autoDraft") else putString("autoDraft", auto.mark()) }.apply()
    }

    fun load() = change({ store.read() to store.checkpoint() }, { problem = notebookProblem(it) }) {
        notes = it.first
        checkpoint = it.second
        owner = owner.reloaded(it.second, marks.getString("autoDraft", null))
        problem = null
    }

    // Only for a damaged file. The damaged copy is kept under a new name, then an empty notebook opens.
    internal fun startNewNotebook() {
        if (problem != NotebookProblem.Damaged) return
        change({
            store.close()
            val name = setAsideNotebook(getApplication<Application>().getDatabasePath(NOTEBOOK_FILE)).firstOrNull()?.name
            // A read error is kept apart, so the kept name is still shown when the new notebook cannot be opened.
            name to runCatching { store.read() to store.checkpoint() }
        }, { problem = notebookProblem(it) }) { (name, opened) ->
            kept = name
            opened.onSuccess { (list, saved) ->
                notes = list
                checkpoint = saved
                rememberAuto(DraftOwner())
                problem = null
            }.onFailure { problem = notebookProblem(it) }
        }
    }

    private val conflict = "Note or saved draft changed. Keep any live text safe and reopen the app to refresh."

    internal fun park(note: Note?, text: String, expected: EditorDraft?) {
        if (draft != text || selected != note || expected != checkpoint || transfer != null || previous != null ||
            notes == null) return
        change({ keepEditorDraft(note, text) { store.writeCheckpoint(expected, it) } }) { saved ->
            if (saved == null) error = conflict else {
                checkpoint = saved
                // Kept by the user: from now on the app leaves it alone.
                rememberAuto(DraftOwner())
                if (draft == text && selected == note) {
                    draft = null
                    selected = null
                }
            }
        }
    }

    // Called when the app stops. The editor stays open, so the text is still there on return.
    // `recovery` is the Home draft recovery switch: without it nothing unsaved is written.
    internal fun keepOnStop(recovery: Boolean) {
        val text = draft ?: return
        val note = selected
        val expected = checkpoint
        if (busy || notes == null || transfer != null || previous != null ||
            !stopWritesDraft(recovery, note, text, expected, owner.own)) return
        change({ keepEditorDraft(note, text) { store.writeCheckpoint(expected, it) } }) { saved ->
            if (saved == null) error = conflict else {
                checkpoint = saved
                rememberAuto(owner.writtenAtStop(saved))
            }
        }
    }

    // Leave editor → Discard edits, and Close on an edit whose text is back to the saved text. The draft the app
    // wrote for this edit goes too. A draft kept by hand stays, and so does an automatic draft of another edit.
    internal fun discardEdits() {
        if (busy) return
        // Read before the editor closes: closing ends the ownership.
        val auto = autoDraftToDrop(checkpoint, owner.own)
        draft = null
        if (auto == null) return
        change({ store.writeCheckpoint(auto, null) }) { removed ->
            if (removed) {
                checkpoint = null
                rememberAuto(DraftOwner())
            }
        }
    }

    private fun idleFor(saved: EditorDraft) = checkpoint == saved && selected == null && draft == null &&
        previous == null && transfer == null

    internal fun resume(saved: EditorDraft, asCopy: Boolean) {
        if (!idleFor(saved)) return
        change({ store.read() to store.checkpoint() }) { (current, stored) ->
            val edit = saved.resume(current, draft, asCopy)
            if (!idleFor(saved) || saved != stored || edit == null) error = conflict else {
                notes = current
                selected = edit.target
                draft = edit.body
                // The edit continues from this draft, so an automatic one follows it again.
                owner = owner.resumed(saved)
            }
        }
    }

    internal fun discard(saved: EditorDraft) {
        if (!idleFor(saved)) return
        change({ store.writeCheckpoint(saved, null) }) { removed ->
            if (removed) {
                checkpoint = null
                rememberAuto(DraftOwner())
            } else error = conflict
        }
    }

    internal var previous by mutableStateOf<String?>(null)
        private set

    // Saving the edit also removes the draft the app wrote for it, in the same step.
    fun save() {
        val body = draft ?: return
        val note = selected
        val auto = autoDraftToDrop(checkpoint, owner.own)
        if (note == null) insert(listOf(body), auto) { draft = null } else update(note, body, auto)
    }

    private fun dropped(auto: EditorDraft?) {
        if (auto != null && checkpoint == auto) {
            checkpoint = null
            rememberAuto(DraftOwner())
        }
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

    private fun update(note: Note, body: String, auto: EditorDraft? = null) {
        if (body == note.text || !canSave(body)) return
        change({
            saveWithDraft({ work -> store.inOneStep(work) },
                { note.revise(body) { _, _, text -> store.replace(note, text) } },
                auto?.let { own -> { store.writeCheckpoint(own, null) } })
        }) { (saved, removed) ->
            if (saved == null) {
                error = "Note changed or missing. Nothing saved. Copy any draft before reopening the app."
            } else {
                notes = notes?.map { if (it.id == note.id) saved else it }
                selected = saved
                draft = null
                previous = null
                if (removed) dropped(auto)
            }
        }
    }

    private fun insert(bodies: List<String>, auto: EditorDraft? = null, saved: (Int) -> Unit) {
        val current = notes ?: return
        if (bodies.isEmpty() || !bodies.all(::canSave)) return
        if (!roomFor(current.size, bodies.size)) {
            error = "Not enough room. Notes hold up to $NOTE_LIMIT. Delete a note first."
            return
        }
        // The file lists its newest note first. Insert backwards so that order survives the import.
        change({
            saveWithDraft({ work -> store.inOneStep(work) }, { store.addAll(bodies.asReversed()) },
                auto?.let { own -> { store.writeCheckpoint(own, null) } })
        }) { (added, removed) ->
            notes = added.asReversed() + current
            query = ""
            pinnedOnly = false
            if (removed) dropped(auto)
            saved(added.size)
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

    internal fun startExportAll() {
        val all = notes ?: return
        if (busy || transfer != null || draft != null || previous != null || selected != null || all.isEmpty()) return
        transfer = NoteTransferStep.ExportAll(all)
    }

    internal fun cancelTransfer() { if (!busy) transfer = null }

    internal fun openTransfer(uri: Uri?) {
        if (transfer != NoteTransferStep.Import || busy) return
        transfer = uri?.let { NoteTransferStep.Unlock(it) }
    }

    internal fun submitPassword(password: CharArray, confirmation: CharArray) {
        val step = transfer
        val encrypting = step is NoteTransferStep.Export || step is NoteTransferStep.ExportAll
        val allowed = !busy && (step is NoteTransferStep.Unlock ||
            encrypting && NoteTransfer.confirmed(password, confirmation))
        confirmation.fill('\u0000')
        if (!allowed) {
            password.fill('\u0000')
            return
        }
        runTransfer(password) {
            when (step) {
                is NoteTransferStep.Export -> NoteTransferStep.Destination(NoteTransfer.encrypt(step.note.text, password), 1, false)
                is NoteTransferStep.ExportAll -> NoteTransferStep.Destination(
                    NoteTransfer.encryptAll(step.notes.map { it.text }, password), step.notes.size, true)
                is NoteTransferStep.Unlock -> {
                    require(step.uri.scheme == "content")
                    val resolver = getApplication<Application>().contentResolver
                    checkNotNull(resolver.openInputStream(step.uri)).use {
                        NoteTransferStep.Review(NoteTransfer.open(it, password))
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
            // Read the file back: a provider can drop or truncate a write without an error.
            val stored = runCatching { checkNotNull(resolver.openInputStream(uri)).use { NoteTransfer.matches(it, step.bytes) } }
            if (stored.getOrNull() == true) NoteTransferStep.Exported(step.count, step.all)
            else NoteTransferStep.Unverified(step.all)
        }
    }

    internal fun saveReviewedNote() {
        val review = transfer as? NoteTransferStep.Review ?: return
        insert(review.bodies) { count -> transfer = NoteTransferStep.Added(count) }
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
                } else "Could not export. Check the destination and try again. An incomplete file may be left at the destination. It can be deleted."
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
        if (checkpoint?.noteId == note.id) {
            error = "This note has a saved draft. Go back to Notes → Review saved draft and discard it before deleting the note."
            return
        }
        change({ store.remove(note) }) {
            notes = notes?.filterNot { it.id == note.id }
            selected = null
            if (notes.isNullOrEmpty()) query = ""
        }
    }

    fun dismissError() { error = null }

    // A corrupt or newer file opens the repair panel at once. Any other error keeps the message.
    private fun reportFailure(reason: SQLiteException) {
        val found = notebookProblem(reason)
        if (found == NotebookProblem.Unavailable) error = UNAVAILABLE_MESSAGE else {
            problem = found
            notes = null
        }
    }

    private fun <T> change(operation: () -> T, failure: (SQLiteException) -> Unit = { reportFailure(it) },
                           success: (T) -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                success(withContext(Dispatchers.IO) { operation() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: SQLiteException) {
                failure(e)
            } catch (_: IOException) {
                error = UNAVAILABLE_MESSAGE
            } catch (_: IllegalStateException) {
                // A store closed during a write is not a crash. The message is the same as for any other access error.
                error = UNAVAILABLE_MESSAGE
            } finally {
                busy = false
            }
        }
    }

    // Last, after every property: nothing that load() reaches is still unset.
    init { load() }

    override fun onCleared() { store.close() }
}
