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
