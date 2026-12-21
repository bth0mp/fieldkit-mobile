package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.FileInputStream

// Start-up parses the newest chats only. Older chats are listed and wait until the owner asks for them.
internal const val SHELF_COUNT = 150
internal const val SHELF_BYTES = 4L * 1024 * 1024
internal const val SHELF_HEAD = 256 * 1024

internal data class ShelfFile(val file: File, val modified: Long, val bytes: Long)
internal data class ChatHead(val pinned: Boolean, val project: Boolean)
internal data class ShelfStart(val load: List<ShelfFile>, val older: List<ShelfFile>)

private const val PINNED_KEY = "\"pinned\":"
private const val PROJECT_KEY = "\"project\":\""

// save() writes these keys last in the first object. JSON escapes every quote inside a string, so these
// exact characters can only be the real keys. Not found within the bound means not pinned and no project.
internal fun chatHead(text: String): ChatHead {
    val pin = text.indexOf(PINNED_KEY)
    val pinned = pin >= 0 && text.startsWith("true", pin + PINNED_KEY.length)
    val at = text.indexOf(PROJECT_KEY)
    val next = if (at < 0) null else text.getOrNull(at + PROJECT_KEY.length)
    return ChatHead(pinned, next != null && next != '"')
}

// Reads at most SHELF_HEAD bytes. Latin-1 keeps one character per byte, so the offsets match the bytes.
internal fun chatHead(file: File): ChatHead {
    val size = minOf(file.length(), SHELF_HEAD.toLong()).toInt()
    val buffer = ByteArray(size)
    var total = 0
    FileInputStream(file).use { input ->
        while (total < size) {
            val count = input.read(buffer, total, size - total)
            if (count < 0) break
            total += count
        }
    }
    return chatHead(String(buffer, 0, total, Charsets.ISO_8859_1))
}

// Newest first. A batch holds at most SHELF_COUNT chats and SHELF_BYTES of files, but always one file,
// so a very large chat cannot stop the next batch from starting.
internal fun shelfBatchEnd(files: List<ShelfFile>, from: Int = 0): Int {
    var count = 0
    var bytes = 0L
    var end = from
    while (end < files.size && count < SHELF_COUNT && (count == 0 || bytes + files[end].bytes <= SHELF_BYTES)) {
        bytes += files[end].bytes
        count++
        end++
    }
    return end
}

// Newest first by file time, as after a restart. Pinned and project chats are read at start-up even when
// they are old, so chats read later can be newer than those. A chat made or changed since it was read has
// no time in `times` and keeps its place at the top. A chat that is already listed is not added again.
internal fun <T> mergeChats(listed: List<T>, added: List<T>, times: Map<String, Long>, id: (T) -> String): List<T> {
    val known = listed.map(id).toSet()
    return (listed + added.filter { id(it) !in known }).sortedByDescending { times[id(it)] ?: Long.MAX_VALUE }
}

// Every saved chat, also the ones on disk that are not read yet.
internal fun chatCount(loaded: Int, older: Int) = loaded + older

// Start-up: the newest batch, then every older file whose first object is pinned or in a project.
// The rest wait in `older`. The head is read only for files beyond the batch.
internal fun shelfStart(files: List<ShelfFile>, head: (ShelfFile) -> ChatHead): ShelfStart {
    val end = shelfBatchEnd(files)
    val load = files.take(end).toMutableList()
    val older = mutableListOf<ShelfFile>()
    for (file in files.drop(end)) {
        val first = head(file)
        if (first.pinned || first.project) load += file else older += file
    }
    return ShelfStart(load, older)
}
