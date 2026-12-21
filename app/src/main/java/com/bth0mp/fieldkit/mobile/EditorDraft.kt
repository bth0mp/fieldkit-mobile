package com.bth0mp.fieldkit.mobile

internal data class EditorDraft(val noteId: Long?, val revision: Long, val body: String) {
    data class Resume(val target: Note?, val body: String)

    fun resume(notes: List<Note>, live: String?, asCopy: Boolean = false): Resume? {
        if (live != null || !canSave(body)) return null
        if (asCopy || noteId == null) return if (notes.size < 100) Resume(null, body) else null
        val target = notes.singleOrNull { it.id == noteId && it.revision == revision } ?: return null
        return Resume(target, body)
    }
}

// Whose the saved draft is. `auto` is a draft the app wrote by itself when it stopped during an edit. A draft
// kept with Keep draft is never automatic. `own` is the automatic draft that belongs to the edit now open: that
// edit wrote it at a stop, or was resumed from it. Only `own` follows the edit (rewritten at the next stop,
// removed when the edit is saved or discarded). An automatic draft found when the app starts belongs to no edit
// until it is resumed, so another edit never replaces or removes it before the user has seen it.
internal data class DraftOwner(val auto: EditorDraft? = null, val own: EditorDraft? = null) {
    // The notebook was read, at start-up or by Retry. An edit that is open keeps the draft it owns if that draft
    // is still the one on file.
    fun reloaded(checkpoint: EditorDraft?, mark: String?): DraftOwner {
        val found = automaticDraft(checkpoint, mark)
        return DraftOwner(found, found.takeIf { it != null && it == own })
    }
    fun writtenAtStop(saved: EditorDraft) = DraftOwner(saved, saved)
    fun resumed(saved: EditorDraft) = copy(own = saved.takeIf { it == auto })
    fun editorClosed() = copy(own = null)
}

// The draft Notes offers for review. None while the notebook is closed: without the notes the draft cannot be
// compared with its original, and the review would say "Original changed or missing" for a note that is fine.
internal fun reviewableDraft(notes: List<Note>?, checkpoint: EditorDraft?): EditorDraft? = checkpoint.takeIf { notes != null }

// A note write and the removal of the automatic draft written for that edit, as one step. `atomically` is the
// notebook's transaction: when the removal fails the write is undone too. Otherwise the note would be saved while
// the editor stays open with an error, and the next Save would add it a second time. The draft is removed only
// when the write saved something. Returns what was saved and whether the draft went.
internal fun <T> saveWithDraft(atomically: (() -> Pair<T, Boolean>) -> Pair<T, Boolean>, write: () -> T,
                               drop: (() -> Boolean)?): Pair<T, Boolean> =
    atomically { write().let { saved -> saved to (saved != null && drop != null && drop()) } }

internal fun keepEditorDraft(note: Note?, body: String?, write: (EditorDraft) -> Boolean): EditorDraft? {
    if (body == null || body == note?.text || !canSave(body)) return null
    return EditorDraft(note?.id, note?.revision ?: 0, body).takeIf(write)
}
