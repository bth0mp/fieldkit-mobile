package com.bth0mp.fieldkit.mobile

import java.util.Locale

// Repository statistics from the public Hugging Face /api/models/{id} endpoint.
internal const val snapshotDate = "2026-12-18"
internal data class Popularity(val downloads: Long?, val likes: Long?, val trend: Long?, val created: String)
internal val snapshots = mapOf(
    "ggml-org/SmolVLM-256M-Instruct-GGUF" to Popularity(62045, 21, 0, "2025-04-21"),
    "bartowski/SmolLM2-360M-Instruct-GGUF" to Popularity(42167, 8, 0, "2024-10-31"),
    "Qwen/Qwen2.5-1.5B-Instruct-GGUF" to Popularity(1281782, 234, 2, "2024-09-17"),
    "Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF" to Popularity(67958, 40, 0, "2024-11-09"),
    "Qwen/Qwen2.5-0.5B-Instruct-GGUF" to Popularity(856715, 174, 1, "2024-09-17"),
    "bartowski/SmolLM2-135M-Instruct-GGUF" to Popularity(212878, 25, 1, "2024-10-31"),
    "litert-community/SmolLM2-135M-Instruct" to Popularity(3325, 4, 0, "2026-05-06"),
    "litert-community/SmolLM2-360M-Instruct" to Popularity(8633, 4, 0, "2026-05-06"),
    "litert-community/Qwen2.5-1.5B-Instruct" to Popularity(240045, 62, 0, "2025-04-30"),
    "litert-community/LFM2.5-350M" to Popularity(1851, 1, 0, "2026-10-13"),
    "litert-community/granite-4.0-350m-litert-lm" to Popularity(15433, 3, 0, "2026-07-15"),
    "litert-community/Qwen2-0.5B-Instruct" to Popularity(827, 1, 0, "2026-06-26"),
    "litert-community/LFM2.5-1.2B-Instruct" to Popularity(5144, 4, 0, "2026-07-22"),
    "litert-community/Phi-4-mini-instruct" to Popularity(20964, 21, 0, "2025-03-05"),
    "litert-community/Qwen3-0.6B" to Popularity(76964, 30, 0, "2025-12-05"),
    "litert-community/OLMo-2-1B-Instruct" to Popularity(584, 5, 0, "2026-06-23"),
    "litert-community/DeepSeek-R1-Distill-Qwen-1.5B" to Popularity(75573, 60, 1, "2025-02-14"),
    "litert-community/SmolLM3-3B" to Popularity(6310, 3, 0, "2026-06-23"),
    "litert-community/Qwen3-4B-Instruct-2507" to Popularity(3895, 6, 0, "2026-06-04"),
    "mpastusiak/sd-1.5-lcm-merged-gguf" to Popularity(1916, 0, 0, "2026-11-07"),
    "hexgrad/Kokoro-82M" to Popularity(13842753, 7549, 40, "2024-12-26"),
    "ggerganov/whisper.cpp" to Popularity(0, 1729, 4, "2023-03-22"),
    "openai/whisper-tiny" to Popularity(1138547, 463, 2, "2022-09-26"),
    "litert-community/FastVLM-0.5B" to Popularity(3088, 18, 0, "2025-12-02"),
    "litert-community/SmolVLM-256M-Instruct" to Popularity(259, 14, 0, "2025-06-28")
)

internal enum class Ranking(val label: String, val apiField: String) {
    Smart("Smart", "downloads"), Trending("Trending", "trendingScore"),
    Downloads("Most downloaded", "downloads"), Likes("Most liked", "likes"), Newest("Newest", "createdAt")
}

internal fun <T> List<T>.ranked(order: Ranking, stats: (T) -> Popularity?): List<T> = when (order) {
    Ranking.Smart -> this
    Ranking.Trending -> sortedWith(compareByDescending<T> { stats(it)?.trend }.thenByDescending { stats(it)?.downloads })
    Ranking.Downloads -> sortedByDescending { stats(it)?.downloads }
    Ranking.Likes -> sortedByDescending { stats(it)?.likes }
    Ranking.Newest -> sortedByDescending { stats(it)?.created }
}

internal fun List<LocalModel>.rankedFiles(order: Ranking) = ranked(order) { snapshots[it.repo] }

internal fun Popularity.caption(order: Ranking): String = buildList {
    downloads?.let { add("${String.format(Locale.US, "%,d", it)} downloads") }
    likes?.let { add("${String.format(Locale.US, "%,d", it)} likes") }
    if (order == Ranking.Trending) trend?.let { add("Trend $it") }
    if (order == Ranking.Newest && created.isNotBlank()) add(created)
}.joinToString(" · ")

internal fun ramLabel(bytes: Long, roundUp: Boolean = false): String {
    if (bytes <= 0L) return "Unknown"
    val tenths = bytes / 100_000_000 + if (roundUp && bytes % 100_000_000 != 0L) 1 else 0
    return "${tenths / 10}.${tenths % 10} GB"
}

// Language support of known base model families, not a claim about every conversion.
internal fun multilingual(repo: String): Boolean = repo in setOf(
    "Qwen/Qwen2.5-0.5B-Instruct-GGUF", "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
    "litert-community/Qwen2-0.5B-Instruct", "litert-community/Qwen2.5-1.5B-Instruct",
    "litert-community/Qwen3-0.6B", "litert-community/Qwen3-4B-Instruct-2507",
    "litert-community/SmolLM3-3B", "litert-community/Phi-4-mini-instruct",
    "litert-community/LFM2.5-1.2B-Instruct", "hexgrad/Kokoro-82M", "openai/whisper-tiny", "ggerganov/whisper.cpp"
)

internal fun multipleLanguages(tags: List<String>): Boolean = "multilingual" in tags ||
    tags.filter { it in setOf("en", "zh", "es", "pt", "fr", "de", "it", "ja", "ko", "ar", "ru", "hi", "tr", "nl", "pl", "uk", "vi", "id", "th", "he", "sv", "fi", "da", "fa") }.distinct().size >= 2

internal enum class BrowseFilter(val label: String) {
    All("All models"), Fits("Fits now"), Installed("On this phone"), Multi("Multilingual"),
    Gguf("GGUF"), Light("Low RAM"), Reasoning("Reasoning"), Vision("Vision"), Speech("Speech synthesis"),
    Transcription("Transcription"), Generate("Image generation")
}

internal fun ModelTab.filtersForTab() = when (this) {
    ModelTab.Text -> listOf(BrowseFilter.All, BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Multi,
        BrowseFilter.Light, BrowseFilter.Gguf, BrowseFilter.Reasoning, BrowseFilter.Vision)
    ModelTab.Voice -> listOf(BrowseFilter.All, BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Multi, BrowseFilter.Speech, BrowseFilter.Transcription)
    ModelTab.Image -> listOf(BrowseFilter.All, BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Vision, BrowseFilter.Generate)
}

internal fun LocalModel.accepts(filter: BrowseFilter, present: Boolean, fit: Fit): Boolean = when (filter) {
    BrowseFilter.All -> true
    BrowseFilter.Fits -> fit.status == "Likely fits" || fit.status == "Ran here"
    BrowseFilter.Installed -> present
    BrowseFilter.Multi -> multilingual(repo)
    BrowseFilter.Light -> loadLabel() == "Low"
    else -> profile().contains(filter.label, true)
}

internal fun HubHit.accepts(filter: BrowseFilter) = when (filter) {
    BrowseFilter.All -> true
    BrowseFilter.Multi -> multi
    BrowseFilter.Fits, BrowseFilter.Installed, BrowseFilter.Light -> false
    else -> task.contains(filter.label, true)
}
