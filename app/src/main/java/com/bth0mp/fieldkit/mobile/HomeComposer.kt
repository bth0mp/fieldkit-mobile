package com.bth0mp.fieldkit.mobile

import androidx.compose.runtime.*

internal enum class HomeMode(val prompt: String, val action: String, val limit: Int) {
    Chat("Ask a question…", "Send question", 1500),
    Library("Search guides, files and notes…", "Search library", 300),
    Image("Describe an image…", "Review image prompt", 360),
    Note("Write a note…", "Edit note", MAX_LENGTH)
}

// Recovery observes text changes only. Attachments stay in memory.
internal class HomeComposer {
    var mode by mutableStateOf(HomeMode.Chat)
    private val drafts = mutableStateMapOf<HomeMode, String>()
    private var guide by mutableStateOf<Passage?>(null)
    var changed: () -> Unit = {}
    fun text(tab: HomeMode) = drafts[tab].orEmpty()
    fun occupied(tab: HomeMode) = text(tab).isNotEmpty() || (tab == HomeMode.Chat && guide != null)
    var input: String
        get() = text(mode)
        set(value) {
            drafts[mode] = value
            changed()
        }
    val ready get() = input.length <= mode.limit && (mode == HomeMode.Library || input.isNotBlank())
    val attachment get() = if (mode == HomeMode.Chat) guide else null
    fun attach(passage: Passage?) { guide = passage }
    fun replacesNote(existing: String?) = !existing.isNullOrEmpty() && existing != input
    fun consume() {
        drafts.remove(mode)
        if (mode == HomeMode.Chat) guide = null
        changed()
    }
}
