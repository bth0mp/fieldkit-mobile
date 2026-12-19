package com.bth0mp.fieldkit.mobile

import java.io.OutputStream
import java.nio.charset.CharacterCodingException

private const val PROJECT_BYTES = 1_000_000
internal class ProjectSnapshot(val bytes: ByteArray, val chats: Int, val turns: Int, val pins: Int, val unknown: Int)

// Only the exact preview can be written. Cancellation and failed writes also consume consent.
internal class ProjectDestination(private var pending: ProjectSnapshot?) {
    fun finish(open: (() -> OutputStream)?): Boolean {
        val snapshot = pending ?: return false
        pending = null
        if (open == null) return false
        open().use { it.write(snapshot.bytes) }
        return true
    }
}

internal fun projectExport(
    project: String, history: List<ThreadLog>, selection: FileSelection? = null,
    files: List<ShelfSource> = emptyList(), excerpts: Boolean = false, instruction: String? = null,
    checkActive: () -> Unit = {}
): ProjectSnapshot {
    require(project.length in 1..40 && project == project.trim())
    require(!excerpts || selection != null)
    val text = StringBuilder()
    fun line(value: String) {
        require(value.length < PROJECT_BYTES - text.length && '\u0000' !in value)
        text.appendLine(value)
    }
    // Indent multiline values so embedded headings don't look like new turns.
    fun field(label: String, value: String) {
        line(label)
        require(value.length <= PROJECT_BYTES - text.length)
        value.lineSequence().forEach { line("  $it") }
    }
    line("Fieldkit project · UTF-8 · saved messages, not verified facts")
    field("Project", project)
    if (instruction != null) field("Project instruction", instruction)
    var unknown = 0
    val versions = selection?.versions.orEmpty()
    if (selection != null) {
        line("\nPinned versions · current labels only, files not checked or included")
        val names = files.groupBy { checkActive(); it.projectKey }
        versions.entries.forEachIndexed { index, (key, version) ->
            val name = names[key]?.singleOrNull()?.name ?: run { unknown++; "Unknown" }
            field("File ${index + 1} · version $version", name)
        }
        line("Saved locations use UTF-16 offsets from zero. Legacy sources may lack locations.")
    }
    var chats = 0
    var turns = 0
    for (log in history) {
        checkActive()
        if (log.temporary || log.project != project) continue
        require(log.turns.isNotEmpty())
        field("\nChat ${++chats}" + if (log.pinned) " · Pinned" else "", log.title.ifBlank { "Untitled" })
        log.turns.forEachIndexed { index, turn ->
            checkActive()
            turns++
            field("Question ${index + 1}", turn.question)
            if (turn.passagesOnly) line(passageLabel(excerpts))
            else {
                field("Model", turn.model)
                field(turn.answerLabel, turn.answer)
            }
            if (turn.partialSearch) line("Partial search · question or results limited")
            if (selection != null && (turn.reference.isNotEmpty() || turn.excerpt.isNotEmpty())) {
                field("Saved references", turn.reference)
                turn.links.forEachIndexed { i, link ->
                    val version = link.edition.ifEmpty { link.digest }
                    val pin = versions.keys.indexOf(link.key).takeIf { it >= 0 && versions[link.key] == version }
                    val file = if (pin == null) "" else " · File ${pin + 1}"
                    line("[${i + 1}]$file · start ${link.start} · length ${link.length} · text fingerprint ${link.digest}")
                    if (link.edition.isNotEmpty()) line("  Archive ${link.edition} · cluster ${link.cluster} · blob ${link.blob}")
                }
                if (excerpts) field("Saved passage", turn.excerpt)
            }
        }
    }
    require(chats > 0)
    checkActive()
    val bytes = try { text.toString().encodeToByteArray(throwOnInvalidSequence = true) }
        catch (e: CharacterCodingException) { throw IllegalArgumentException("Invalid text", e) }
    require(bytes.size <= PROJECT_BYTES)
    return ProjectSnapshot(bytes, chats, turns, versions.size, unknown)
}
