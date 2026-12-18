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

internal fun keepEditorDraft(note: Note?, body: String?, write: (EditorDraft) -> Boolean): EditorDraft? {
    if (body == null || body == note?.text || !canSave(body)) return null
    return EditorDraft(note?.id, note?.revision ?: 0, body).takeIf(write)
}
