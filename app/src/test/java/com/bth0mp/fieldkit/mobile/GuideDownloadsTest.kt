package com.bth0mp.fieldkit.mobile

import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuideDownloadsTest {
    @get:Rule val temp = TemporaryFolder()
    private val bytes = "%PDF-1.7\nguide\n%%EOF".toByteArray()
    private val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val guide = Guide("g", "Water: safe to drink?", "Water and sanitation", "CDC", 2020, 2, false,
        bytes.size.toLong(), sha, "https://example.org/water.pdf")
    private val shelfFolder by lazy { File(temp.root, "pdf") }
    private val staging by lazy { File(temp.root, "staging") }
    private val staged get() = guide.transfer.location(staging)
    private val part get() = guide.transfer.partial(staging)
    private val requests = mutableListOf<Connection>()

    // The network: the one thing faked. Everything from the response to the shelf is the app's own code.
    private class Connection(url: URL, private val code: Int, private val body: InputStream,
                             private val range: String? = null, private val location: String? = null,
                             private val dropped: () -> Unit = {}) : HttpURLConnection(url) {
        // As openGuideConnection sets it.
        init { instanceFollowRedirects = false }
        override fun connect() = Unit
        override fun disconnect() = dropped()
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getInputStream() = body
        override fun getHeaderField(name: String?) = when (name) {
            "Content-Range" -> range
            "Location" -> location
            else -> null
        }
    }

    private fun whole(body: ByteArray = bytes): (URL) -> Connection = { Connection(it, 200, body.inputStream()) }

    private fun downloads(limit: Long = PDF_BYTES, metered: Boolean = false, io: CoroutineDispatcher = Dispatchers.Unconfined,
                          answer: (URL) -> Connection = { error("No request expected") }) =
        GuideDownloads(PdfShelf(shelfFolder, limit), staging, { listOf(guide) }, CoroutineScope(Dispatchers.Unconfined),
            { metered }, { url -> answer(url).also(requests::add) }, io)

    private fun shelved() = PdfShelf(shelfFolder).books()

    // Gives `first` bytes and then fails, as a lost connection does.
    private fun breaking(first: Int): (URL) -> Connection = { url ->
        val body = object : InputStream() {
            var sent = false
            override fun read(): Int = throw IOException("reset")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) throw IOException("reset")
                sent = true
                bytes.copyInto(b, off, 0, first)
                return first
            }
        }
        Connection(url, 200, body)
    }

    private fun GuideDownloads.run() = runBlocking { start(guide)!!.join() }

    @Test fun aDownloadedGuideIsOnTheShelfAndStillThereAfterARestart() {
        val downloads = downloads(answer = whole())
        assertEquals(listOf(guide), downloads.guides)
        assertTrue(downloads.onPhone.isEmpty())
        downloads.run()
        val book = shelved().single()
        assertTrue(book.file.name.startsWith(guide.shelfId))
        assertEquals("Water safe to drink", book.title)
        assertArrayEquals(bytes, book.file.readBytes())
        assertEquals(book, downloads.onPhone[guide.id])
        assertNull(downloads.current)
        assertNull(downloads.problem)
        assertFalse(staged.exists())
        assertFalse(part.exists())
        assertNull(downloads.start(guide))
        assertEquals(book, downloads().onPhone[guide.id])
        assertEquals(1, requests.size)
    }

    @Test fun aBrokenConnectionResumesWhereItStoppedEvenAfterARestart() {
        val first = downloads(answer = breaking(7))
        first.run()
        assertTrue(shelved().isEmpty())
        assertEquals(7L, part.length())
        assertEquals(7L, first.saved[guide.id])
        assertTrue(first.problem!!.text, "Resume" in first.problem!!.text)

        val next = downloads(answer = { url ->
            Connection(url, 206, bytes.copyOfRange(7, bytes.size).inputStream(), "bytes 7-${bytes.size - 1}/${bytes.size}")
        })
        assertEquals(7L, next.saved[guide.id])
        next.run()
        assertEquals("bytes=7-", requests.last().getRequestProperty("Range"))
        assertArrayEquals(bytes, shelved().single().file.readBytes())
        assertTrue(next.saved.isEmpty())
    }

    @Test fun aWrongFileNeverReachesTheShelfAndCanBeDownloadedAgain() {
        val wrong = bytes.copyOf().also { it[10] = 'X'.code.toByte() }
        val downloads = downloads(answer = whole(wrong))
        downloads.run()
        assertTrue(shelved().isEmpty())
        assertFalse(staged.exists())
        assertFalse(part.exists())
        assertTrue(downloads.saved.isEmpty())
        assertTrue(downloads.problem!!.text, "checksum" in downloads.problem!!.text)
        downloads(answer = whole()).run()
        assertEquals(1, shelved().size)
    }

    @Test fun aFailedSaveKeepsTheFileAndTheRetryNeedsNoConnection() {
        // A shelf that takes nothing this large stands in for a save that fails.
        val failing = downloads(limit = 4, answer = whole())
        failing.run()
        assertTrue(shelved().isEmpty())
        assertArrayEquals(bytes, staged.readBytes())
        assertEquals(guide.bytes, failing.saved[guide.id])
        assertTrue(failing.problem!!.text, "Nothing needs downloading again" in failing.problem!!.text)

        // On mobile data too: nothing is sent, so nothing is asked.
        val retry = downloads(metered = true)
        retry.run()
        assertNull(retry.ask)
        assertEquals(1, shelved().size)
        assertFalse(staged.exists())
        assertEquals(1, requests.size)
    }

    @Test fun aMeteredConnectionIsAskedAboutBeforeAnythingIsSent() {
        val downloads = downloads(metered = true, answer = whole())
        assertNull(downloads.start(guide))
        assertEquals(guide, downloads.ask)
        assertTrue(requests.isEmpty())
        downloads.cancelMetered()
        assertNull(downloads.ask)
        downloads.start(guide)
        downloads.allowMetered()
        runBlocking { withTimeout(5_000) { while (downloads.current != null) delay(10) } }
        assertEquals(1, shelved().size)
    }

    @Test fun aFullShelfIsReportedWithoutDownloading() {
        val shelf = PdfShelf(shelfFolder)
        repeat(PDF_BOOKS) { shelf.save("Map $it", bytes.inputStream()) {} }
        val downloads = downloads()
        downloads.run()
        assertTrue(downloads.problem!!.text, "full" in downloads.problem!!.text)
        assertTrue(requests.isEmpty())
    }

    @Test fun savingTheSameGuideAgainKeepsOneCopy() {
        val shelf = PdfShelf(shelfFolder)
        val first = shelf.save("Water", bytes.inputStream(), guide.shelfId) {}
        assertEquals(first, shelf.save("Water", bytes.inputStream(), guide.shelfId) {})
        assertEquals(first, shelf.save("Other name", bytes.inputStream(), guide.shelfId) {})
        assertEquals(first, shelved().single())
        repeat(PDF_BOOKS - 1) { shelf.save("Map $it", bytes.inputStream()) {} }
        // A full shelf still answers for a copy it already has.
        assertEquals(first, shelf.save("Water", bytes.inputStream(), guide.shelfId) {})
        assertThrows(IllegalArgumentException::class.java) { shelf.save("Water", bytes.inputStream(), "../x") {} }
    }

    @Test fun leavingTheAppPausesKeepsThePartAndResumeFinishesIt() = runBlocking {
        val waiting = CountDownLatch(1)
        val closed = CountDownLatch(1)
        var calls = 0
        val downloads = downloads(io = Dispatchers.IO, answer = { url ->
            if (calls++ > 0) Connection(url, 206, bytes.copyOfRange(5, bytes.size).inputStream(),
                "bytes 5-${bytes.size - 1}/${bytes.size}")
            else Connection(url, 200, object : InputStream() {
                var sent = false
                override fun read(): Int = throw IOException()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (!sent) { sent = true; bytes.copyInto(b, off, 0, 5); return 5 }
                    waiting.countDown()
                    closed.await()
                    throw IOException("closed")
                }
            }, dropped = { closed.countDown() })
        })
        withTimeout(5_000) { while (downloads.guides.isEmpty()) delay(10) }
        val job = downloads.start(guide)!!
        assertTrue(waiting.await(5, java.util.concurrent.TimeUnit.SECONDS))
        // One at a time.
        assertNull(downloads.start(guide))
        assertNull(downloads.discard(guide))
        downloads.pauseForLeaving()
        withTimeout(5_000) { job.join() }
        assertEquals(guide, downloads.left)
        assertNull(downloads.current)
        assertNull(downloads.problem)
        assertEquals(5L, part.length())
        assertEquals(5L, downloads.saved[guide.id])
        assertTrue(shelved().isEmpty())

        downloads.resumeLeft()
        assertNull(downloads.left)
        withTimeout(5_000) { while (downloads.current != null) delay(10) }
        assertEquals(1, shelved().size)
    }

    private fun moved(url: URL, to: String) = Connection(url, 302, "".byteInputStream(), location = to)

    // The page says only the named site is contacted.
    @Test fun aRedirectIsFollowedOnTheSameSiteOnly() {
        val away = downloads(answer = { moved(it, "https://elsewhere.example.net/water.pdf") })
        away.run()
        assertEquals(1, requests.size)
        assertTrue(shelved().isEmpty())
        assertTrue(away.problem!!.text, "example.org" in away.problem!!.text)

        requests.clear()
        downloads(answer = { if (it.path == "/water.pdf") moved(it, "/new/water.pdf") else whole()(it) }).run()
        assertEquals("https://example.org/new/water.pdf", requests.last().url.toString())
        assertEquals(1, shelved().size)
    }

    @Test fun savedFilesOfAGuideThatChangedOrLeftTheListAreDeleted() {
        staging.mkdirs()
        val old = "0".repeat(64) + ".litertlm"
        val stale = listOf(old, "$old.part", "$old.part.id").map { File(staging, it).apply { writeText("old") } }
        part.writeBytes(bytes.copyOf(7))
        val downloads = downloads()
        assertTrue(stale.none { it.exists() })
        assertEquals(7L, part.length())
        assertEquals(7L, downloads.saved[guide.id])
    }

    @Test fun discardRemovesTheSavedPart() {
        val downloads = downloads(answer = breaking(7))
        downloads.run()
        runBlocking { downloads.discard(guide)!!.join() }
        assertFalse(part.exists())
        assertTrue(downloads.saved.isEmpty())
        assertNull(downloads.problem)
    }

    // Three guides with their own files. `answers` overrides what one of them gets.
    private val shelfOfThree = listOf("a", "b", "c").map { id ->
        val body = "%PDF-1.7 $id".toByteArray()
        guide.copy(id = id, title = "Guide $id", bytes = body.size.toLong(), url = "https://$id.example.org/$id.pdf",
            sha = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) })
    }
    private fun batch(metered: () -> Boolean = { false }, limit: Long = PDF_BYTES, answer: (URL) -> Connection = ::served) =
        GuideDownloads(PdfShelf(shelfFolder, limit), staging, { shelfOfThree }, CoroutineScope(Dispatchers.Unconfined),
            { metered() }, { url -> tried += url; answer(url).also(requests::add) }, Dispatchers.Unconfined)
    private val tried = mutableListOf<URL>()
    private fun served(url: URL) = Connection(url, 200, "%PDF-1.7 ${url.path.trim('/').removeSuffix(".pdf")}".byteInputStream())
    // The downloader reads the network on a thread of its own. Here the next guide also starts there, so `current` is
    // empty for a moment between two guides. In the app both happen in one step on the main thread.
    private fun GuideDownloads.settle() = runBlocking {
        withTimeout(10_000) { while (current != null || (batch > 0 && ask == null)) delay(2) }
    }
    private fun asked() = requests.map { it.url.path }

    @Test fun aBatchFetchesEachGuideThatIsNotOnThePhone() {
        val downloads = batch()
        downloads.start(shelfOfThree[1])
        downloads.settle()
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertEquals(downloads.problem?.text + tried, listOf("/b.pdf", "/a.pdf", "/c.pdf"), asked())
        assertEquals(setOf("a", "b", "c"), downloads.onPhone.keys)
        assertTrue(downloads.current == null && downloads.queue.isEmpty() && downloads.problem == null)
        assertNull("nothing left to fetch", downloads.startAll(shelfOfThree))
    }

    @Test fun oneFailureDoesNotEndTheBatchAndIsNamedAtTheEnd() {
        val downloads = batch { url -> if ("b.pdf" in url.path) Connection(url, 503, "".byteInputStream()) else served(url) }
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertEquals(setOf("a", "c"), downloads.onPhone.keys)
        assertNull(downloads.problem!!.id)
        assertTrue(downloads.problem!!.text, "1 guide was not downloaded: Guide b" in downloads.problem!!.text)
        // A damaged saved part fails again on every try, whatever the connection.
        assertTrue(downloads.problem!!.text, "discard its saved part" in downloads.problem!!.text)
    }

    @Test fun aLostConnectionEndsTheBatch() {
        val many = List(8) { shelfOfThree[0].copy(id = "x$it", title = "Guide $it", sha = "$it".repeat(64)) }
        val downloads = batch { throw IOException("offline") }
        downloads.startAll(many)
        downloads.settle()
        assertEquals("three failures in a row are enough", 3, tried.size)
        assertTrue(downloads.queue.isEmpty())
        assertTrue(downloads.problem!!.text, "8 guides were not downloaded" in downloads.problem!!.text)
    }

    @Test fun aFullShelfEndsTheBatch() {
        repeat(PDF_BOOKS) { File(shelfFolder.apply { mkdirs() }, "${java.util.UUID.randomUUID()}-Copy.pdf").writeText("x") }
        val downloads = batch()
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertTrue(requests.isEmpty() && downloads.queue.isEmpty())
        assertTrue(downloads.problem!!.text, "shelf is full" in downloads.problem!!.text)
    }

    @Test fun mobileDataIsAskedAboutOnceForTheWholeBatch() {
        val downloads = batch(metered = { true })
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertEquals(shelfOfThree[0], downloads.ask)
        assertEquals(2, downloads.queue.size)
        assertTrue(requests.isEmpty())
        downloads.cancelMetered()
        assertTrue(downloads.queue.isEmpty() && downloads.ask == null)
        downloads.startAll(shelfOfThree)
        downloads.settle()
        downloads.allowMetered()
        downloads.settle()
        assertEquals(3, downloads.onPhone.size)
    }

    @Test fun losingWifiDuringABatchAsksBeforeUsingMobileData() {
        val downloads = batch(metered = { requests.isNotEmpty() })
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertEquals(1, requests.size)
        assertEquals("b", downloads.ask?.id)
        downloads.allowMetered()
        downloads.settle()
        assertEquals(3, downloads.onPhone.size)
    }

    @Test fun leavingJustAsAGuideFinishesKeepsTheRestForResume() {
        lateinit var downloads: GuideDownloads
        var leave = true
        downloads = GuideDownloads(PdfShelf(shelfFolder), staging, { shelfOfThree }, CoroutineScope(Dispatchers.Unconfined),
            { false }, { url -> served(url).also(requests::add) }, Dispatchers.Unconfined, added = { if (leave) { leave = false; downloads.pauseForLeaving() } })
        downloads.startAll(shelfOfThree)
        downloads.settle()
        assertEquals(setOf("a"), downloads.onPhone.keys)
        assertEquals("b", downloads.left?.id)
        downloads.resumeLeft()
        downloads.settle()
        assertEquals(3, downloads.onPhone.size)
    }

    @Test fun pausingEndsTheBatchAndLeavingTheAppKeepsItForResume() {
        for (leaving in listOf(false, true)) {
            requests.clear(); shelfFolder.deleteRecursively(); staging.deleteRecursively()
            var act: (() -> Unit)? = null
            val downloads = batch { url -> act?.invoke(); act = null; served(url) }
            act = { if (leaving) downloads.pauseForLeaving() else downloads.pause() }
            downloads.startAll(shelfOfThree)
            downloads.settle()
            assertEquals(1, requests.size)
            assertNull(downloads.current)
            assertTrue(downloads.queue.isEmpty())
            assertEquals(if (leaving) "a" else null, downloads.left?.id)
            downloads.resumeLeft()
            downloads.settle()
            assertEquals(if (leaving) 3 else 0, downloads.onPhone.size)
        }
    }
}
