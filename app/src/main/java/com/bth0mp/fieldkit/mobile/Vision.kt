package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

private const val SOURCE = "ggml-org/SmolVLM-256M-Instruct-GGUF"
private const val REVISION = "b9e4379657e1450d04d02eec8e345667265b0a00"
internal val visionModel = LocalModel("SmolVLM 256M · Q8", SOURCE, REVISION,
    "SmolVLM-256M-Instruct-Q8_0.gguf", 175054528L,
    "2a31195d3769c0b0fd0a4906201666108834848db768af11de1d2cef7cd35e65")
private val projector = LocalModel("SmolVLM · visual encoder", SOURCE, REVISION,
    "mmproj-SmolVLM-256M-Instruct-Q8_0.gguf", 103769856L,
    "7e943f7c53f0382a6fc41b6ee0c2def63ba4fded9ab8ed039cc9e2ab905e0edd")
internal val visionFiles = listOf(visionModel, projector)
internal fun visionReady(saved: Set<String>) = visionFiles.all { it.sha in saved }
internal fun Capacity.visionFit(saved: Set<String>, ran: Boolean = false): Fit {
    if (!visionReady(saved) && plan(visionFiles, saved).bytes + STORAGE_RESERVE >= disk)
        return Fit("Not enough storage", false)
    return fit(visionModel, installed = true, ran = ran)
}

internal fun Capacity.visionLabel(saved: Set<String>): String {
    val bytes = plan(visionFiles, saved).bytes
    val total = visionFiles.sumOf { it.size }
    return when {
        visionReady(saved) || bytes == total -> "${(total + 999999) / 1000000} MB · 2 files"
        bytes == 0L -> "Ready to verify"
        else -> "${(bytes + 999999) / 1000000} MB left"
    }
}

internal fun photoSample(width: Int, height: Int): Int {
    require(width in 1..8192 && height in 1..8192)
    val edge = maxOf(width, height)
    require(edge <= 6 * minOf(width, height))
    var sample = 1
    // Decode at most 1024 px, then filter down instead of losing small details.
    while (edge > 1024 * sample) sample *= 2
    return sample
}

internal fun photoSize(width: Int, height: Int): Pair<Int, Int> {
    require(width in 1..1024 && height in 1..1024)
    val edge = maxOf(width, height, 512)
    fun scaled(n: Int) = maxOf(1, (n * 512 + edge / 2) / edge)
    return scaled(width) to scaled(height)
}

internal fun photoQuestion(raw: String): ByteArray {
    val text = raw.replace('<', '‹').replace('\u0000', ' ').trim()
    require(text.isNotEmpty() && text.length <= 360)
    return text.encodeToByteArray()
}

internal suspend fun describePhoto(root: File, rgb: ByteArray, width: Int, height: Int, question: String): Generated {
    val task = currentCoroutineContext()
    val prompt = photoQuestion(question)
    for (file in visionFiles) {
        check(checkModelOnce(root, file) { task.ensureActive() } == ModelCheck.Verified)
    }
    val output = ByteArrayOutputStream()
    val code = NativeCpu.describe(visionModel.location(root).absolutePath, projector.location(root).absolutePath,
        rgb, width, height, prompt) { piece ->
        if (task.isActive) output.write(piece)
        task.isActive
    }
    task.ensureActive()
    check(code == 0 || code == 1)
    val text = output.toString("UTF-8").trimEnd('\uFFFD').trim().also { check(it.isNotBlank()) }
    return Generated(text, if (code == 1) ReplyStop.Length else ReplyStop.Complete)
}

// A photo answer stops at 96 tokens. Say so when that cut it.
internal fun Generated.photoAnswer() = if (stop != ReplyStop.Length) text else
    "$text\n\nCut off at the length limit. Ask about one detail for a shorter answer."
