package com.bth0mp.fieldkit.mobile

import java.io.EOFException
import java.io.File
import java.io.UTFDataFormatException
import java.nio.file.Files

// Only format errors mean damage. An I/O error must never move a readable file, and neither must a
// cancelled task: CancellationException is an IllegalStateException by type.
internal fun Throwable.isDamage() = this !is java.util.concurrent.CancellationException &&
    (this is IllegalArgumentException || this is IllegalStateException ||
        this is EOFException || this is UTFDataFormatException)

// The damaged copy is kept beside the original under a new name. Nothing is deleted or overwritten.
internal fun File.setAside(): File {
    var number = 0
    while (true) {
        val target = File(parentFile, if (number == 0) "$name.damaged" else "$name.damaged-$number")
        if (!target.exists()) return target.also { Files.move(toPath(), it.toPath()) }
        number++
    }
}

// Moves without replacing: a name that appears in the meantime makes the move fail.
internal fun moveFile(from: File, to: File) {
    Files.move(from.toPath(), to.toPath())
}

// The set moves under one suffix: the first one that is free for every name in the set. Files move in the
// order given. If a move fails, the files already moved go back, and the failure is thrown.
internal fun setAsideSet(files: List<File>, move: (File, File) -> Unit = ::moveFile): List<File> {
    var number = 0
    while (true) {
        val targets = files.map { File(it.parentFile, if (number == 0) "${it.name}.damaged" else "${it.name}.damaged-$number") }
        if (targets.none { it.exists() }) return moveAll(files.zip(targets), move)
        number++
    }
}

private fun moveAll(pairs: List<Pair<File, File>>, move: (File, File) -> Unit): List<File> {
    val done = mutableListOf<Pair<File, File>>()
    try {
        for ((source, target) in pairs) {
            move(source, target)
            done += source to target
        }
    } catch (failure: Throwable) {
        for ((source, target) in done.asReversed()) runCatching { move(target, source) }.onFailure { failure.addSuppressed(it) }
        throw failure
    }
    return pairs.map { it.second }
}
