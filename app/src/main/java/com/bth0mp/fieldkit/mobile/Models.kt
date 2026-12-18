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
    val key get() = if (this == pictureModel) "$sha.gguf" else if (repo.startsWith("litert-community/") && catalog.any { it.sha == sha })
        catalog.first { it.sha == sha }.file else "$sha.litertlm"
    fun location(root: File) = File(root, key)
    val label get() = "${size / 1000000} MB"

    fun download(root: File, progress: (Long) -> Unit) {
        val target = location(root)
        require(root.usableSpace > size + 150_000_000)
        val part = File(root, "$key.part")
        val url = URL("https://huggingface.co/$repo/resolve/$revision/$file")
        val connection = url.openConnection() as HttpsURLConnection
        connection.connectTimeout = 20000
        connection.readTimeout = 30000
        connection.setRequestProperty("Accept-Encoding", "identity")
        try {
            check(connection.responseCode == 200)
            connection.inputStream.use { source ->
                part.outputStream().use { verifiedCopy(source, it, size, sha, progress) }
            }
            check(part.renameTo(target))
        } finally {
            connection.disconnect()
            part.delete()
        }
    }
}

val catalog = listOf(
    LocalModel("SmolLM2 135M", "litert-community/SmolLM2-135M-Instruct", "f7e76881373410af03873a1d92e939495ba98f7b",
        "SmolLM2_135M_Instruct.litertlm", 142819328, "ccdc5c85735743f081b7d44ca309cab569f76c0f2f0e8e163449a63721969c37"),
    LocalModel("SmolLM2 360M", "litert-community/SmolLM2-360M-Instruct", "327625a06971d1333da38549f7680e30ced80a6e",
        "SmolLM2_360M_instruct.litertlm", 373719040, "8e2834da211b439751af968ed650febdde5a8cb8d88bc6c1a3059f049caa5c2e"),
    LocalModel("Qwen 2.5 1.5B", "litert-community/Qwen2.5-1.5B-Instruct", "60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b",
        "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm", 1597922856, "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e")
)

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