package com.bth0mp.fieldkit.mobile

// What this phone is doing for the user right now. One model runs at a time, so engine work blocks other
// engine work. A download or import fetches a file that nothing uses yet: it blocks other transfers, model
// removal and the speed test, but not a reply with a model that is already installed.
internal data class LocalWork(val reply: Boolean = false, val image: Boolean = false, val dictation: Boolean = false,
                              val test: Boolean = false, val photo: Boolean = false, val writing: Boolean = false,
                              val transfer: Boolean = false) {
    val engineFree get() = !reply && !image && !dictation && !test && !photo && !writing
    val transferFree get() = engineFree && !transfer
    val any get() = !transferFree

    // Why Send is off although the message is ready. A running reply shows Stop where Send was.
    val wait: String? get() = when {
        image -> "Creating an image. Send works again when it is done."
        photo -> "Answering a photo question. Send works again when it is done."
        test -> "A speed test or kit reply is running. Send works again when it is done."
        dictation -> "Dictation is running. Send works again when it is done."
        writing -> "Writing help is running. Send works again when it is done."
        else -> null
    }
}

// A reply that waits for the user's choice (stopped, or finished but not saved) is not work: nothing runs, so
// the screen may time out as usual. Everything else that is running still counts.
internal fun LocalWork.withoutWaitingReply(waiting: Boolean) = if (waiting) copy(reply = false) else this

// Why Home cannot send a question right now, or null. A reply or an image uses the engine. A download or an
// import holds a question up only while no chat model is installed: Home can then wait for a catalog download
// and send when it is done, but not for an import or for a file from outside the catalog.
internal fun homeQuestionWait(reply: Boolean, image: Boolean, hasModel: Boolean, importing: Boolean,
                              otherDownload: Boolean): String? = when {
    reply -> "Reply in progress"
    image -> "Creating an image"
    hasModel -> null
    importing -> "Import in progress"
    otherDownload -> "Download in progress"
    else -> null
}
