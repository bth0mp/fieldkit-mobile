package com.bth0mp.fieldkit.mobile

import android.app.ActivityManager
import android.app.Application

internal val voiceModel = LocalModel("Whisper Tiny · Q5", "ggerganov/whisper.cpp",
    "5359861c739e955e79d9a303bcbc70fb988958b1", "ggml-tiny-q5_1.bin", 32152673L,
    "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7")

val pictureModel = LocalModel("Stable Diffusion 1.5 · LCM", "mpastusiak/sd-1.5-lcm-merged-gguf",
    "51eb5bc23f22957f6aa2f4b821972500024f316b", "sd-1.5-lcm-merged-q8_0.gguf", 1801604880,
    "84dcd46827cf0d82efe6a440e635603c2482da47adcca8ebf563e33f0c7d524f")

fun LocalModel.advice() = when (this) {
    in visionFiles -> "Ask about a photo • English • two files"
    voiceModel -> "Offline dictation • up to 30 seconds"
    pictureModel -> "Offline images • 384 × 384"
    else -> when (name) {
        "SmolLM2 135M · GGUF Q4" -> "Smallest chat download • simple prompts"
        "SmolLM2 360M · GGUF Q4" -> "Short answers • small download for older phones"
        "Qwen 2.5 0.5B · GGUF Q4" -> "Multilingual chat • compact CPU model"
        "Qwen 2.5 1.5B · GGUF Q4" -> "Multilingual writing and guide summaries • more RAM"
        "Qwen 2.5 Coder 0.5B · GGUF Q4" -> "Explain short code snippets • check results before use"
        "LFM2.5 350M" -> "Short answers and extracting facts"
        "Granite 4.0 350M" -> "Short prompts • limited context"
        "Qwen2 0.5B" -> "Everyday chat on older phones"
        "LFM2.5 1.2B" -> "Follow instructions and summarize notes"
        "Phi-4 Mini" -> "Reasoning and writing • high-memory phones"
        "SmolLM2 135M" -> "Simple prompts • LiteRT-LM"
        "SmolLM2 360M" -> "Quick chats and short passages"
        "Qwen 2.5 1.5B" -> "For longer answers and writing"
        "Qwen3 0.6B · Q4" -> "Small download • needs extra RAM"
        "Qwen3 0.6B · Standard" -> "Everyday questions in multiple languages"
        "OLMo 2 1B" -> "English chat on midrange phones"
        "DeepSeek R1 · Qwen 1.5B" -> "Reasoning tasks • slower replies"
        "SmolLM3 3B" -> "Summarize guides on newer phones"
        "Qwen3 4B Instruct" -> "Detailed answers • high-memory phones"
        else -> "Community file • features may vary"
    }
}

data class DownloadPlan(val files: List<LocalModel>, val ready: Boolean, val bytes: Long)

fun Capacity.plan(chosen: List<LocalModel>, installed: Set<String>): DownloadPlan {
    val files = chosen.flatMap { if (it in visionFiles) visionFiles else listOf(it) }
        .distinctBy { it.sha }.filterNot { it.sha in installed }
    val bytes = files.sumOf { it.size - savedBytes(it) }
    val ready = files.isNotEmpty() && files.all { fit(it).allowed } && bytes + STORAGE_RESERVE < disk
    return DownloadPlan(files, ready, bytes)
}

// Pick a general chat model; users can opt in to specialist code and reasoning models.
fun Capacity.recommended(installed: Set<String> = emptySet()) = catalog.lastOrNull {
    !it.name.startsWith("DeepSeek") && !it.name.contains("Coder") && it.name != "Phi-4 Mini" &&
        fit(it, it.sha in installed).status == "Likely fits"
}

// First-run choices: the pick for this phone first, then the smallest download.
internal fun firstChoices(pick: LocalModel?) = listOfNotNull(pick) + catalog.sortedBy { it.size }.filter { it != pick }

fun setupOptions(pick: LocalModel?, saved: Set<String>) = (catalog + pictureModel + voiceModel)
    .filterNot { it.sha in saved }.sortedByDescending { it == pick } + listOfNotNull(visionModel.takeUnless { visionReady(saved) })

fun Capacity.bundle(installed: Set<String>): List<LocalModel> = buildList {
    for (model in catalog) {
        if (model.sha !in installed && fit(model).status == "Likely fits" && plan(this + model, installed).ready) add(model)
    }
}

data class Fit(val status: String, val allowed: Boolean = true)

data class Capacity(val total: Long, val available: Long, val disk: Long, val low: Boolean,
                    val partials: Map<String, Long> = emptyMap()) {
    fun savedBytes(model: LocalModel) = partials[model.key]?.takeIf { it in 1..model.size } ?: 0L

    fun downloadLabel(model: LocalModel): String {
        val saved = savedBytes(model)
        return when {
            saved == 0L -> model.label
            saved == model.size -> "${model.label} · Ready to verify"
            else -> "${saved * 100 / model.size}% saved · ${(model.size - saved + 999999) / 1000000} MB left"
        }
    }
    fun fit(model: LocalModel, installed: Boolean = false, ran: Boolean = false): Fit {
        val image = model == pictureModel
        if (!image && model !in visionFiles && model != voiceModel && !model.isGgufChat() && !safeModelPath(model.repo, model.file)) return Fit("Unsupported", false)
        if (model.size !in 1..4_000_000_000L) return Fit("Unknown", false)
        if (!installed && disk <= model.size - savedBytes(model) + STORAGE_RESERVE) return Fit("Not enough storage", false)
        if (low) return Fit("Low memory now", false)
        if (total <= 0 || available <= 0) return Fit("Unknown")
        val budget = model.memoryBudget()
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
    val parts = noBackupFilesDir.listFiles().orEmpty().filter {
        it.name.endsWith(".litertlm.part") || it.name.endsWith(".gguf.part") || it.name.endsWith(".bin.part")
    }.associate { it.name.removeSuffix(".part") to it.length() }
    return Capacity(info.totalMem, info.availMem, noBackupFilesDir.usableSpace, info.lowMemory, parts)
}

// Estimate weights, working memory and headroom, not response quality or a runtime guarantee.
internal fun LocalModel.memoryBudget(): Long {
    if (this in visionFiles) return 1_500_000_000L // Both weights, buffers and context
    val estimate = size + if (this == pictureModel) 1_400_000_000L else 700_000_000L + size / 3
    // Both Qwen3 0.6B exports have a float KV cache (~2 GiB CPU peak).
    return if (repo == "litert-community/Qwen3-0.6B") maxOf(estimate, 2_500_000_000L) else estimate
}

internal fun LocalModel.loadLabel() = when {
    memoryBudget() < 1_600_000_000L -> "Low"
    memoryBudget() < 3_000_000_000L -> "Medium"
    else -> "High"
}
