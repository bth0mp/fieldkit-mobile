package com.bth0mp.fieldkit.mobile

internal enum class ModelTab(val filters: Map<String, String>) {
    Text(mapOf("litert-lm" to "LiteRT-LM")),
    Voice(mapOf("text-to-speech" to "Speech synthesis", "automatic-speech-recognition" to "Transcription")),
    Image(mapOf("text-to-image" to "Image generation", "image-text-to-text" to "Vision"))
}

internal fun hubPage(repo: String) = if (safeRepo(repo)) "https://huggingface.co/$repo" else null

internal fun LocalModel.profile(): String {
    val task = when {
        isGgufChat() -> "Text · GGUF · llama.cpp"
        this in visionFiles -> "Vision · photo questions"
        this == voiceModel -> "Transcription · whisper.cpp"
        this == pictureModel -> "Image generation"
        name.startsWith("DeepSeek") || name == "Phi-4 Mini" -> "Text · Reasoning"
        repo.contains("VLM", true) || file.contains("-VL_", true) -> "Vision · text input only here"
        this in catalog -> "Text"
        else -> "LiteRT-LM · untested"
    }
    return "$task · ${loadLabel()} load" + if (multilingual(repo)) " · Multilingual" else ""
}

internal fun LocalModel.matchesModel(term: String) = listOf(name, repo, file, advice(), profile()).any {
    it.contains(term.trim(), ignoreCase = true)
}

internal data class HubHit(val repo: String, val tab: ModelTab, val task: String,
    val stats: Popularity? = snapshots[repo], val multi: Boolean = multilingual(repo)) {
    fun matches(term: String) = "$repo $task ${if (multi) "multilingual" else ""}".contains(term.trim(), ignoreCase = true)
}

// These are reference cards, never files passed to the text or diffusion engine.
internal val exploreModels = listOf(
    HubHit("hexgrad/Kokoro-82M", ModelTab.Voice, "Speech synthesis"),
    HubHit("openai/whisper-tiny", ModelTab.Voice, "Speech transcription"),
    HubHit("litert-community/FastVLM-0.5B", ModelTab.Image, "Vision · image questions"),
    HubHit("litert-community/SmolVLM-256M-Instruct", ModelTab.Image, "Vision · image descriptions")
)
