package com.bth0mp.fieldkit.mobile

import java.io.*
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private val segment = Regex("[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,160}")
fun safeRepo(id: String) = id.split('/').let { it.size == 2 && it.all(segment::matches) }
fun safeModelPath(repo: String, file: String) = safeRepo(repo) && file.endsWith(".litertlm") &&
    file.length <= 300 && file.split('/').all(segment::matches)

data class LocalModel(val name: String, val repo: String, val revision: String, val file: String,
                      val size: Long, val sha: String) {
    // Retain original filenames for the first three models; new files share search's hash keys.
    val key get() = if (this == pictureModel) "$sha.gguf" else
        originalModels.firstOrNull { it.sha == sha && it.repo == repo }?.file ?: "$sha.litertlm"
    fun location(root: File) = File(root, key)
    val label get() = "${(size + 999_999L) / 1_000_000L} MB"

    fun download(root: File, progress: (Long) -> Unit) {
        val url = URL("https://huggingface.co/$repo/resolve/$revision/$file")
        val connection = url.openConnection() as HttpsURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("Accept-Encoding", "identity")
        try {
            transfer(root, progress) { range ->
                if (range != null) connection.setRequestProperty("Range", range)
                val code = connection.responseCode
                check(code == 200 || code == 206)
                val length = connection.contentLengthLong
                val encoding = connection.contentEncoding
                DownloadResponse(code, connection.getHeaderField("Content-Range"), connection.inputStream, length, encoding)
            }
        } finally {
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

val catalog = (originalModels + listOf(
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