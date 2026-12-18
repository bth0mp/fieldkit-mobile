package com.bth0mp.fieldkit.mobile

import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONObject

private fun api(path: String): String {
    val conn = URL("https://huggingface.co/api/models$path").openConnection() as HttpsURLConnection
    conn.connectTimeout = 12000; conn.readTimeout = 15000
    try {
        check(conn.responseCode == 200)
        return conn.inputStream.bufferedReader().use { reader ->
            buildString {
                val chars = CharArray(8192)
                while (true) {
                    val n = reader.read(chars)
                    if (n < 0) break
                    require(length + n <= 2_000_000)
                    append(chars, 0, n)
                }
            }
        }
    } finally { conn.disconnect() }
}

private fun JSONObject.counter(key: String) = optLong(key, -1L).takeIf { it >= 0L }

internal fun searchHub(query: String, tab: ModelTab, order: Ranking = Ranking.Smart): List<HubHit> {
    if (safeRepo(query)) return listOf(HubHit(query, tab, "Direct lookup · task unknown", stats = null))
    val q = URLEncoder.encode(query, "UTF-8")
    return tab.filters.flatMap { (tag, task) ->
        val data = JSONArray(api("?search=$q&filter=$tag&limit=40&sort=${order.apiField}&direction=-1"))
        (0 until data.length()).mapNotNull { index ->
            val item = data.getJSONObject(index)
            val id = item.optString("id")
            if (!safeRepo(id) || item.optString("gated", "false") != "false" || item.optBoolean("private")) return@mapNotNull null
            val labels = item.optJSONArray("tags")
            val tags = List(minOf(labels?.length() ?: 0, 256)) { labels?.optString(it).orEmpty().lowercase() }
            val profile = buildList {
                add(task)
                if (tab == ModelTab.Text && ("image-text-to-text" in tags || "multimodal" in tags)) add("Vision · text input only here")
                if ("reasoning" in tags) add("Reasoning")
            }.joinToString(" · ")
            val stats = Popularity(item.counter("downloads"), item.counter("likes"), item.counter("trendingScore"),
                item.optString("createdAt").take(10).takeIf { it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")) }.orEmpty())
            HubHit(id, tab, profile, stats, multilingual(id) || multipleLanguages(tags))
        }
    }.distinctBy { it.repo }.ranked(order) { it.stats }
}

fun modelFiles(repo: String): List<LocalModel> {
    require(safeRepo(repo))
    ggufChat.find { it.repo.equals(repo, true) }?.let { return listOf(it) }
    val result = JSONObject(api("/$repo?blobs=true"))
    val rev = result.getString("sha")
    require(result.getString("id").equals(repo, true) && rev.matches(Regex("[0-9a-f]{40}")))
    if (result.optString("gated", "false") != "false") return emptyList()
    val files = result.getJSONArray("siblings")
    return (0 until files.length()).mapNotNull {
        val item = files.getJSONObject(it)
        val file = item.optString("rfilename")
        val hash = item.optJSONObject("lfs")?.optString("sha256") ?: return@mapNotNull null
        val size = item.optLong("size")
        if (!safeModelPath(repo, file) || !hash.matches(Regex("[0-9a-f]{64}")) || size !in 1..4_000_000_000L) null
        else catalog.find { it.sha == hash && it.repo == repo } ?: LocalModel(repo.substringAfter('/'), repo, rev, file, size, hash)
    }.sortedBy { it.size }
}

fun LocalModel.metadata() = JSONObject().put("file", file).put("name", name).put("repo", repo)
    .put("revision", revision).put("size", size).put("sha", sha).toString()

fun parseModel(raw: String) = runCatching {
    val obj = JSONObject(raw)
    LocalModel(obj.getString("name"), obj.getString("repo"), obj.getString("revision"), obj.getString("file"),
        obj.getLong("size"), obj.getString("sha")).also {
        require(safeModelPath(it.repo, it.file) && it.sha.matches(Regex("[0-9a-f]{64}")))
    }
}.getOrNull()
