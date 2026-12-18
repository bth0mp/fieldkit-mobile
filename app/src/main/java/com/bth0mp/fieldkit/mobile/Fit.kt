package com.bth0mp.fieldkit.mobile

import android.app.ActivityManager
import android.app.Application

val pictureModel = LocalModel("Stable Diffusion 1.5 · LCM", "mpastusiak/sd-1.5-lcm-merged-gguf",
    "51eb5bc23f22957f6aa2f4b821972500024f316b", "sd-1.5-lcm-merged-q8_0.gguf", 1801604880,
    "84dcd46827cf0d82efe6a440e635603c2482da47adcca8ebf563e33f0c7d524f")

fun LocalModel.advice() = when (this) {
    catalog[0] -> "Smallest download • simple prompts"
    catalog[1] -> "Quick chats and short passages"
    catalog[2] -> "For longer answers and writing"
    pictureModel -> "Offline images • 384 × 384"
    else -> "Community file • features may vary"
}

data class Fit(val status: String, val allowed: Boolean = true)

data class Capacity(val total: Long, val available: Long, val disk: Long, val low: Boolean) {
    fun fit(model: LocalModel, installed: Boolean = false, ran: Boolean = false): Fit {
        val image = model == pictureModel
        if (!image && !safeModelPath(model.repo, model.file)) return Fit("Unsupported", false)
        if (model.size !in 1..4_000_000_000L) return Fit("Unknown", false)
        if (!installed && disk <= model.size + 150_000_000L) return Fit("Not enough storage", false)
        if (low) return Fit("Low memory now", false)
        if (total <= 0 || available <= 0) return Fit("Unknown")
        // Budget for model weights, activations and OS headroom, not a runtime guarantee.
        val budget = model.size + if (image) 1_400_000_000L else 700_000_000L + model.size / 3
        return when {
            total < budget + 800_000_000L -> Fit("Not enough RAM", false)
            available < budget -> Fit("Tight on RAM")
            ran -> Fit("Ran here")
            else -> Fit("Likely fits")
        }
    }
}

fun Application.capacity(): Capacity {
    val info = ActivityManager.MemoryInfo()
    getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return Capacity(info.totalMem, info.availMem, noBackupFilesDir.usableSpace, info.lowMemory)
}
