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
