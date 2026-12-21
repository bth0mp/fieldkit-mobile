package com.bth0mp.fieldkit.mobile

import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadCancelTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun cancelEndsAStalledConnectionAtOnce() {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val received = CompletableDeferred<Unit>()
        Thread {
            try {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                    received.complete(Unit)
                    Thread.sleep(60_000)
                }
            } catch (_: Exception) { }
        }.apply { isDaemon = true; start() }
        try {
            val model = catalog.first { it.file.endsWith(".litertlm") }.copy(size = 1000L, sha = "0".repeat(64))
            val root = folder.root
            runBlocking {
                val download = launch(Dispatchers.IO) {
                    // The app's own opener refuses plain http. The test server on this machine has no certificate.
                    model.fetch(root, URL("http://127.0.0.1:${server.localPort}/model.litertlm"),
                        open = { it.openConnection() as java.net.HttpURLConnection }) {}
                }
                withTimeout(10_000) { received.await() }
                download.cancel()
                withTimeout(5_000) { download.join() }
                assertTrue(download.isCancelled)
            }
            assertFalse(model.partial(root).exists())
            assertFalse(model.location(root).exists())
        } finally { server.close() }
    }

    @Test fun theStatusTextSaysPausingAndVerifying() {
        assertEquals("Pausing…", transferStatus(40, pausing = true))
        assertEquals("40%", transferStatus(40, pausing = false))
        assertEquals("Verifying", transferStatus(100, pausing = false))
    }

    // Home, the first question and the Chats header show a download too. A row that prints the bare percentage
    // keeps saying "40%" for up to 30 seconds after Pause, with nothing to show that the tap was taken.
    @Test fun everyRowThatShowsATransferUsesTheStatusText() {
        val bare = Regex("""\b(chat|vm)\.percent\}\s*%""")
        val rows = java.io.File("src/main/java/com/bth0mp/fieldkit/mobile").listFiles().orEmpty()
            .filter { it.extension == "kt" }
            .flatMap { file -> file.readLines().filter(bare::containsMatchIn).map { "${file.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), rows)
    }

    // The app asks for a pause every time it leaves the screen. With nothing running, that must not
    // leave the next download's row saying Pausing… with its Pause button off.
    @Test fun onlyARunningDownloadIsShownAsPausing() {
        assertTrue(pausesTransfer(active = true, importing = false))
        assertFalse(pausesTransfer(active = false, importing = false))
        assertFalse(pausesTransfer(active = true, importing = true))
    }
}
