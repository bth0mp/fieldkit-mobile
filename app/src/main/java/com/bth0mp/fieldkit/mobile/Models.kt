package com.bth0mp.fieldkit.mobile

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

// LiteRT names its compiled cache after the model file it was given: <file>_<id>.xnnpack_cache in the cache folder.
// Removal and the storage figure both use this one function, so they cannot drift apart.
private fun LocalModel.ownsCache(file: File) =
    file.isFile && file.name.startsWith("${key}_") && file.name.endsWith(".xnnpack_cache")

internal fun LocalModel.liteRtCaches(cacheDir: File): List<File> = cacheDir.listFiles().orEmpty().filter(::ownsCache)

internal enum class ModelRemoval { Removed, CacheLeft, ModelLeft }

// A cache can be built again, a model file cannot. So the caches go first, and the model stays installed
// until they are gone: a removal that stopped half way can be tried again.
internal fun LocalModel.remove(root: File, cacheDir: File, delete: (File) -> Boolean = File::delete): ModelRemoval {
    if (!liteRtCaches(cacheDir).map(delete).all { it }) return ModelRemoval.CacheLeft
    return if (delete(location(root))) ModelRemoval.Removed else ModelRemoval.ModelLeft
}

// One listing of the cache folder for all models, by model key. File work: not for the main thread.
internal fun liteRtCacheSizes(cacheDir: File, models: List<LocalModel>): Map<String, Long> {
    val files = cacheDir.listFiles().orEmpty()
    return models.associate { model -> model.key to files.filter(model::ownsCache).sumOf { it.length() } }
        .filterValues { it > 0 }
}

internal fun megabyteLabel(bytes: Long) = "${(bytes + 999_999L) / 1_000_000L} MB"

// Fixed text, sent with every request the app makes. Raise the number together with versionName.
internal const val USER_AGENT = "FieldkitAI/0.1"

// Every request opens through here, so no call site can send Android's default agent (phone model and build).
// Every address the app calls is https; anything else is refused before a byte is sent.
internal fun openFieldkitConnection(url: URL): HttpURLConnection {
    require(url.protocol == "https")
    return (url.openConnection() as HttpURLConnection).apply { setRequestProperty("User-Agent", USER_AGENT) }
}

private val segment = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,160}")
fun safeRepo(id: String) = id.split('/').let { it.size == 2 && it.all(segment::matches) }
fun safeModelPath(repo: String, file: String) = safeRepo(repo) && file.endsWith(".litertlm") &&
    file.length <= 300 && file.split('/').all(segment::matches)

data class LocalModel(val name: String, val repo: String, val revision: String, val file: String,
                      val size: Long, val sha: String) {
    // Retain original filenames for the first three models; new files share search's hash keys.
    val key get() = when {
        this == voiceModel -> "$sha.bin"
        this == pictureModel || this in visionFiles || isGgufChat() -> "$sha.gguf"
        else -> originalModels.firstOrNull { it.sha == sha && it.repo == repo }?.file ?: "$sha.litertlm"
    }
    fun location(root: File) = File(root, key)
    val label get() = megabyteLabel(size)

    suspend fun download(root: File, progress: (Long) -> Unit) =
        fetch(root, URL("https://huggingface.co/$repo/resolve/$revision/$file"), progress = progress)

    internal suspend fun fetch(root: File, url: URL, open: (URL) -> HttpURLConnection = ::openFieldkitConnection,
                               progress: (Long) -> Unit) = coroutineScope {
        check(!location(root).exists() || location(root).length() != size)
        pinTransfer(root)
        fun prepare(target: URL) = open(target).apply {
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Accept-Encoding", "identity")
        }
        var connection = prepare(url)
        // Cancelling closes the socket, so a read blocked on a stalled server ends at once.
        val stopper = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { connection.disconnect() }
        }
        try {
            transfer(root, progress) { range ->
                var hops = 0
                var code: Int
                while (true) {
                    if (range != null) connection.setRequestProperty("Range", range)
                    code = connection.responseCode
                    if (connection.instanceFollowRedirects || code !in setOf(301, 302, 303, 307, 308)) break
                    // An opener that turns redirects off has them followed here, and only on the same site.
                    val next = URL(connection.url, checkNotNull(connection.getHeaderField("Location")))
                    check(next.host == url.host && ++hops <= 3)
                    connection.disconnect()
                    connection = prepare(next)
                    ensureActive()
                }
                check(code == 200 || code == 206)
                val length = connection.contentLengthLong
                val encoding = connection.contentEncoding
                DownloadResponse(code, connection.getHeaderField("Content-Range"), connection.inputStream, length, encoding)
            }
        } catch (e: IOException) {
            // A cancelled transfer reports its socket error as cancellation, not as a failed download.
            ensureActive()
            throw e
        } finally {
            stopper.cancel()
            connection.disconnect()
        }
    }
}

private val originalModels = listOf(
    LocalModel("SmolLM2 135M", "litert-community/SmolLM2-135M-Instruct", "f7e76881373410af03873a1d92e939495ba98f7b",
        "SmolLM2_135M_Instruct.litertlm", 142819328, "ccdc5c85735743f081b7d44ca309cab569f76c0f2f0e8e163449a63721969c37"),
    LocalModel("SmolLM2 360M", "litert-community/SmolLM2-360M-Instruct", "327625a06971d1333da38549f7680e30ced80a6e",
        "SmolLM2_360M_instruct.litertlm", 373719040, "8e2834da211b439751af968ed650febdde5a8cb8d88bc6c1a3059f049caa5c2e"),
    LocalModel("Qwen 2.5 1.5B", "litert-community/Qwen2.5-1.5B-Instruct", "60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b",
        "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm", 1597922856, "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e")
)

internal val ggufChat = listOf(
    LocalModel("SmolLM2 135M · GGUF Q4", "bartowski/SmolLM2-135M-Instruct-GGUF",
        "09816acd5d99df7be770d85ea30822623dab342c", "SmolLM2-135M-Instruct-Q4_K_M.gguf", 105454432L,
        "2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d"),
    LocalModel("Qwen 2.5 0.5B · GGUF Q4", "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
        "9217f5db79a29953eb74d5343926648285ec7e67", "qwen2.5-0.5b-instruct-q4_k_m.gguf", 491400032L,
        "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"),
    LocalModel("SmolLM2 360M · GGUF Q4", "bartowski/SmolLM2-360M-Instruct-GGUF",
        "7be6f65f1db715fe5dc5a4634c0d459b4eed42ec", "SmolLM2-360M-Instruct-Q4_K_M.gguf", 270590880L,
        "2fa3f013dcdd7b99f9b237717fa0b12d75bbb89984cc1274be1471a465bac9c2"),
    LocalModel("Qwen 2.5 1.5B · GGUF Q4", "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
        "91cad51170dc346986eccefdc2dd33a9da36ead9", "qwen2.5-1.5b-instruct-q4_k_m.gguf", 1117320736L,
        "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e"),
    LocalModel("Qwen 2.5 Coder 0.5B · GGUF Q4", "Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF",
        "ebb2015119c907b064c512bf053e945850b5875f", "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf", 491400064L,
        "1d9614638d18024d0fbb36575a15f1302a3adf044df10345688ec4f6e1c4ff32")
)

internal fun LocalModel.isGgufChat() = this in ggufChat

val catalog = (originalModels + ggufChat + listOf(
    LocalModel("LFM2.5 350M", "litert-community/LFM2.5-350M", "a51120746117f97216916a3302e10987c577170e",
        "LFM2.5-350M_int8_v0200.litertlm", 406388736L, "86ec4d2d36b3a3b982fc90ff7a95b673f85444d6cfc70d926320d9e460b66d53"),
    LocalModel("Granite 4.0 350M", "litert-community/granite-4.0-350m-litert-lm", "6f1e9bce89b174930a79de82d0dcdede708f8c34",
        "granite-4.0-350m_q8_ekv1280.litertlm", 468209584L, "c8e9a29493f62b7c44461fb36980987c4c1454c75e95f57ba0539a8edc9dce76"),
    LocalModel("Qwen2 0.5B", "litert-community/Qwen2-0.5B-Instruct", "6412f2b6afabca3cc299dcac80740dc856ef298d",
        "Qwen2_0.5B_Instruct.litertlm", 647377840L, "0f01cc004b8eb62b92ba6be85ed05a248ba0d2f78af94c4949b313eccfb4c157"),
    LocalModel("LFM2.5 1.2B", "litert-community/LFM2.5-1.2B-Instruct", "7a6204d4189f9ee83f20ed380007194866c3b94f",
        "LFM2.5-1.2B-Instruct_int8_v0200.litertlm", 1248985088L, "1daff49ce91983f18e7f55eaa55e61e370ca960435d390dad2d962fb75bc8f30"),
    LocalModel("Phi-4 Mini", "litert-community/Phi-4-mini-instruct", "56afc01737f19f1b3fc9713be1f9cc859e4684b6",
        "Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.litertlm", 3910090752L, "7764d4deb53800578307be33039476b38a6c370fff71bedb3c0552563e23ab02"),
    LocalModel("Qwen3 0.6B · Q4", "litert-community/Qwen3-0.6B", "8d42ab5f1db14cad987fac57aeb17d070f9e180d",
        "Qwen3-0.6B_dynamic_wi4b32_afp32.litertlm", 343490560L, "bf1aba9ce8d963124407353c6aa4cbf72eba78db21ae133de983eac672ce83e0"),
    LocalModel("Qwen3 0.6B · Standard", "litert-community/Qwen3-0.6B", "8d42ab5f1db14cad987fac57aeb17d070f9e180d",
        "Qwen3-0.6B.litertlm", 613722264L, "c5f39b4191926786c3e6668b62af4d6eb15248dfc7a5348252a9b406f33f2108"),
    LocalModel("OLMo 2 1B", "litert-community/OLMo-2-1B-Instruct", "d447c2c786512067eb822c5ca15c8ccf0910aee4",
        "OLMo-2-1B-Instruct_q4_block32_ekv4096.litertlm", 933789696L, "625bacab866b2802524d758cfa16533d47d7a573b81b72087f257b88bff4e17f"),
    LocalModel("DeepSeek R1 · Qwen 1.5B", "litert-community/DeepSeek-R1-Distill-Qwen-1.5B", "1e4af2ff557cbb7b7ff12ff4b0a7a1fac1f126a5",
        "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv4096.litertlm", 1833451520L, "69b35f01759eed765641ab4af589bbe98131fd2825662a086d9037409b8c1295"),
    LocalModel("SmolLM3 3B", "litert-community/SmolLM3-3B", "31b930cf81cb1dbb99154d225989706d6468a26e",
        "SmolLM3-3B_q4_block32_ekv4096.litertlm", 2004664320L, "7ff3bf595a29cc8784d0cb6f68325922e70c2e5f3ac2e0050eb6a0bd5290468c"),
    LocalModel("Qwen3 4B Instruct", "litert-community/Qwen3-4B-Instruct-2507", "5862a95566351c2b2350bdc5503e03ee91e9999a",
        "qwen3_4b_instruct_2507_mixed_int4.litertlm", 2659057664L, "9e48b165836256f5344d9d044930607b9c47f6ef34e27f82e96881664f3ba2fd")
)).sortedBy { it.size }

fun verifiedCopy(input: InputStream, output: OutputStream, size: Long, sha: String, step: (Long) -> Unit) {
    val digest = MessageDigest.getInstance("SHA-256")
    val bytes = ByteArray(131072)
    var count = 0L
    while (true) {
        val n = input.read(bytes)
        if (n < 0) break
        count += n
        require(count <= size)
        digest.update(bytes, 0, n)
        output.write(bytes, 0, n)
        step(count)
    }
    require(count == size && digest.digest().joinToString("") { "%02x".format(it) } == sha)
}
