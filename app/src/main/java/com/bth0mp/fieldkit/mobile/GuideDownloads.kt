package com.bth0mp.fieldkit.mobile

import java.io.File
import java.io.InputStream
import java.math.BigInteger
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import javax.net.ssl.HttpsURLConnection
import org.jsoup.Jsoup

private const val PAGE_LIMIT = 256_000
private fun fingerprint(text: String) = BigInteger(1, MessageDigest.getInstance("SHA-256")
    .digest(text.toByteArray())).toString(16).padStart(64, '0')

internal class FieldGuide(val title: String, val url: String, val sha: String, val bytes: Int) {
    val park = url.startsWith("https://www.nps.gov/")
    val topic = if (park) "Outdoors" else "Weather"
    val publisher = if (park) "National Park Service" else "National Weather Service"
    val filename = "$title - ${if (park) "NPS" else "NWS"}.txt"
    val header = "$title\n$publisher · Offline text excerpt\n$url\n\n"

    fun matches(file: File): Boolean = try {
        if (file.name != filename || file.length() !in 1L..PAGE_LIMIT.toLong()) false else {
            val text = file.readText()
            text.startsWith(header) && fingerprint(text.substring(header.length)) == sha
        }
    } catch (_: Exception) { false }
}

// Hash the extracted text, not site navigation, timestamps or page layout.
internal val fieldGuides = listOf(
    FieldGuide("Ten essentials", "https://www.nps.gov/articles/10essentials.htm",
        "bf8131763d64b5b4878f010a1d909b2b4aeb6a1025ad54643e1cceaddfc8bd89", 5167),
    FieldGuide("Hike smart", "https://www.nps.gov/articles/hiking-safety.htm",
        "dcb629812479676e7d1bbc632805e1c3adf8f5af4710328e8e4818ddbb6a2594", 10197),
    FieldGuide("Setting up a campsite", "https://www.nps.gov/subjects/camping/finding-and-setting-up-a-campsite.htm",
        "557f8a8a9e15c96cea1bda294767451613b52ee97268d9529d10461f6c061730", 5369),
    FieldGuide("Camping gear", "https://www.nps.gov/subjects/camping/what-to-bring.htm",
        "8e8970093924b41320d5d6deb42e9b9cfa8ebf884b3ac863294933b87f9e1754", 6524),
    FieldGuide("Lightning safety", "https://www.weather.gov/safety/lightning-tips",
        "d2d6ff9d4102a0ff0083322d04492c949f633bc1b34aff5d6dd0c7f1056a7423", 1357),
    FieldGuide("During a flood", "https://www.weather.gov/safety/flood-during",
        "62364f377188537b8cd196d22a5f55ab262d57a789e61ab745f997aa7242b040", 1680),
    FieldGuide("Winter storm preparation", "https://www.weather.gov/safety/winter-before",
        "e806db69c0c22145605f35c9d59fe2206c35d5aff4c9383c6325e52db4aff84f", 3706),
    FieldGuide("During a heat wave", "https://www.weather.gov/safety/heat-during",
        "b9042e3c5b3d5e57ff4610bb18c628388c22235e19f9785aef9acb4ed0bc1003", 6094),
    FieldGuide("Tornado safety", "https://www.weather.gov/safety/tornado-during",
        "1a57c187eecf54b91cd27d56791caf38bd9ca887291cf452a8f5e62480cd0454", 1246),
    FieldGuide("Driving in fog", "https://www.weather.gov/safety/fog-driving",
        "3cb57b7ee0049a44aa191c508c985b6bfa04b51c173dd7246ddd75dcce9542b2", 1382),
    FieldGuide("Extreme cold", "https://www.weather.gov/safety/cold-before",
        "69cc31698d85d5d096275b09eaf17b0d0eeb35c84a1dde255e8ad6524f1ad583", 2324)
)

internal fun browseGuides(query: String): List<FieldGuide> {
    val term = query.trim()
    return fieldGuides.filter { it.title.contains(term, true) || it.publisher.contains(term, true) || it.topic.contains(term, true) }
}

private val space = Regex("[\\s\\p{Z}]+")
private fun extractGuide(guide: FieldGuide, html: String): String {
    val doc = Jsoup.parse(html)
    doc.select("script,style,noscript,figure,iframe,.one-third-last,form,nav,footer,button").remove()
    val sections = doc.select(if (guide.park) ".ArticleTextGroup.TextWrapped" else ".cms-content")
    return sections.asSequence().flatMap { section ->
        section.select("h1,h2,h3,h4,h5,p,li,br,tr,div").forEach { it.prependText("\n").appendText("\n") }
        section.wholeText().lineSequence()
    }.map { it.replace(space, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n\n")
}

internal fun saveGuide(root: File, guide: FieldGuide, input: InputStream, check: () -> Unit): String {
    val buffer = ByteArray(PAGE_LIMIT + 1)
    var size = 0
    while (size <= PAGE_LIMIT) {
        check()
        val n = input.read(buffer, size, buffer.size - size)
        if (n < 0) break
        if (n == 0) return "Incomplete download"
        size += n
    }
    if (size > PAGE_LIMIT) return "Page too large"
    check()
    val body = extractGuide(guide, buffer.decodeToString(0, size, throwOnInvalidSequence = true))
    if (body.isBlank() || fingerprint(body) != guide.sha) return "Source changed · not saved"
    val bytes = (guide.header + body).toByteArray()
    require(bytes.size == guide.bytes && bytes.size <= PAGE_LIMIT)
    check()
    val result = GuidePack(listOf(GuideRow(guide.filename, "Ready", bytes)), 0).confirm(root)
    return if (result.count == 1) "Saved" else result.rows.single().status
}

internal fun downloadGuide(root: File, guide: FieldGuide, check: () -> Unit): String {
    require(guide in fieldGuides)
    return try {
        check()
        val connection = URL(guide.url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "text/html")
            val started = System.nanoTime()
            if (connection.responseCode != 200 || connection.contentType?.substringBefore(';')?.trim()?.equals("text/html", true) != true)
                return "Source unavailable"
            connection.inputStream.use { stream ->
                saveGuide(root, guide, stream) {
                    check()
                    if (System.nanoTime() - started > 30_000_000_000L) throw java.net.SocketTimeoutException()
                }
            }
        } finally { connection.disconnect() }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { "Download failed · check connection" }
}
