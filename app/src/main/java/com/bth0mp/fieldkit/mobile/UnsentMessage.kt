package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal const val DRAFTS_FILE = "home-drafts-v1"
private const val MESSAGE_LIMIT = 1500

// Beside the Home drafts, so that "Turn off and erase" removes it with them.
internal fun unsentFile(drafts: File) = File(drafts.parentFile, "${drafts.name}.message")

// What Chats would lose with the app's process: the text in the message field, or a sent question that has
// no reply yet. A temporary chat gives nothing, so its text never reaches storage. The field cannot be edited
// while a reply runs, so both are set only for a moment, when a stopped or failed reply puts its question back
// in the field. The field wins then: it holds that same question.
internal fun unsentText(temporary: Boolean, draft: String, pending: String) =
    if (temporary) "" else draft.ifBlank { pending }

// True when a change empties the message field. The copy kept for a restart is then removed at once, not at
// the next leave: text the user deleted must not come back if Android ends the app in between.
internal fun emptiesMessage(before: String, after: String) = before.isNotBlank() && after.isBlank()

// Kept only while Home draft recovery is on. That feature's file is the switch, as it is for the Home drafts.
// Private app storage, not encrypted by Fieldkit. Text only, never an attachment.
// Under the same lock as the Home drafts file (recoveryFiles), so the look at the switch and the write that
// follows it cannot have Turn off and erase in between.
internal class UnsentMessage(private val switch: File, private val sync: (FileOutputStream) -> Unit = { it.fd.sync() }) {
    private val file = unsentFile(switch)
    private val temp = File(file.parentFile, "${file.name}.tmp")

    // Writes the text, or removes the copy when there is nothing to keep or recovery is off.
    // Text over the limit leaves the last good copy alone, as Home recovery does.
    fun keep(text: String): Unit = synchronized(recoveryFiles) {
        Files.deleteIfExists(temp.toPath())
        if (!switch.exists() || text.isBlank()) {
            Files.deleteIfExists(file.toPath())
            return
        }
        if (text.length > MESSAGE_LIMIT) return
        val bytes = text.encodeToByteArray()
        if (file.isFile && file.length() == bytes.size.toLong() && file.readBytes().contentEquals(bytes)) return
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(bytes)
                sync(stream)
            }
            Files.move(temp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { temp.delete() }
    }

    // The text to put back at start-up, or null. A copy found while recovery is off is removed, never handed back.
    fun take(): String? = synchronized(recoveryFiles) {
        Files.deleteIfExists(temp.toPath())
        if (!switch.exists()) {
            Files.deleteIfExists(file.toPath())
            return null
        }
        if (!file.isFile || file.length() !in 1..MESSAGE_LIMIT * 4L) return null
        val text = try { file.readBytes().decodeToString(throwOnInvalidSequence = true) }
        catch (_: CharacterCodingException) { return null }
        text.takeIf { it.isNotBlank() && it.length <= MESSAGE_LIMIT }
    }
}
