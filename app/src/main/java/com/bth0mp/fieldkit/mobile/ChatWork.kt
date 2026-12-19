package com.bth0mp.fieldkit.mobile

// Only in memory. A confirmation applies to what was actually on screen, not a future draft.
internal data class ChatWork(val id: String, val draft: String, val source: Passage?) {
    val occupied get() = draft.isNotEmpty() || source != null
    fun losesOnDelete(target: String) = id == target && occupied
    fun permits(discard: ChatWork?) = if (discard == null) !occupied else this == discard
}
