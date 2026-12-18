package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

internal enum class HomeMode(val prompt: String, val action: String, val limit: Int) {
    Chat("Ask a question…", "Send question", 1500),
    Library("Search guides, files and notes…", "Search library", 300),
    Image("Describe an image…", "Review image prompt", 360),
    Note("Write a note…", "Edit note", MAX_LENGTH)
}

// In-memory only. Moving between modes must not transfer a passage or send a different draft.
internal class HomeComposer {
    var mode by mutableStateOf(HomeMode.Chat)
    private val drafts = mutableStateMapOf<HomeMode, String>()
    private var guide by mutableStateOf<Passage?>(null)
    var input: String
        get() = drafts[mode].orEmpty()
        set(value) { drafts[mode] = value }
    val ready get() = input.length <= mode.limit && (mode == HomeMode.Library || input.isNotBlank())
    val attachment get() = if (mode == HomeMode.Chat) guide else null
    fun attach(passage: Passage?) { guide = passage }
    fun replacesNote(existing: String?) = !existing.isNullOrEmpty() && existing != input
    fun consume() {
        drafts.remove(mode)
        if (mode == HomeMode.Chat) guide = null
    }
}
