package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class GuideDownloadTest {
    @Test fun libraryOffersDirectDownloadsAlongsideImport() {
        val screen = File("src/main/java/com/bth0mp/fieldkit/mobile/LibraryScreen.kt").readText()
        assertTrue(screen.contains("Import guide pack"))
        assertTrue("Missing Download guides entry", screen.contains("Download guides"))
    }

    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()
    private val sample = FieldGuide("Storm", "https://www.weather.gov/safety/example",
        "1fadc1d912fa6c0c1202370ad7ecd539231de2310b90e667c99eb498f9a16a78", 133)
    private val html = """<nav>ignore</nav><div class="cms-content"><h2>Weather safety</h2>
        <script>untrusted</script><p>Bring spare batteries.</p></div>"""

    @Test fun onlyVerifiedTextIsPublishedAndSearchableWithoutNetwork() {
        val root = folder.newFolder()
        val saved = saveGuide(root, sample, html.byteInputStream()) {}
        assertEquals("Saved", saved)
        val file = root.listFiles()!!.single()
        assertTrue(sample.matches(file))
        val passage = searchShelf(listOf(importedText(file)), "batteries").hits.single().read()
        assertTrue(passage.body.contains(sample.url))
        assertFalse(passage.body.contains("untrusted"))
        assertFalse(passage.body.contains("ignore"))
    }

    @Test fun noPartialOrChangedTextEvenWhenStopped() {
        val root = folder.newFolder()
        for (source in listOf("", html.replace("spare", "wet"), html + "x".repeat(256000))) {
            assertNotEquals("Saved", saveGuide(root, sample, source.byteInputStream()) {})
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            saveGuide(root, sample, html.byteInputStream()) { throw java.util.concurrent.CancellationException() }
        }
        assertTrue(root.list()!!.isEmpty())
    }

    @Test fun matchingNameDoesNotImplyVerifiedCopyOrAllowReplacement() {
        val root = folder.newFolder()
        val file = File(root, sample.filename).apply { writeText("My own trip") }
        assertFalse(sample.matches(file))
        assertEquals("Already in Library", saveGuide(root, sample, html.byteInputStream()) {})
        assertEquals("My own trip", file.readText())
    }

    @Test fun fixedCatalogueUsesOnlyKnownHttpsSources() {
        assertTrue(fieldGuides.isNotEmpty())
        assertEquals(fieldGuides.size, fieldGuides.distinctBy { it.filename.lowercase() }.size)
        fieldGuides.forEach {
            assertTrue(it.url.matches(Regex("https://www[.](nps|weather)[.]gov/[a-z0-9./-]+")))
            assertTrue(it.sha.matches(Regex("[0-9a-f]{64}")))
        }
        assertThrows(IllegalArgumentException::class.java) { downloadGuide(folder.root, sample) {} }
    }

    @Test fun searchMatchesTitlePublisherAndTopicBeforePackSelection() {
        val packs = browseGuides("  Outdoors ")
        assertTrue(packs.isNotEmpty())
        assertTrue(packs.all { it.park })
        assertEquals(packs, browseGuides("Park Service"))
        assertEquals("Lightning safety", browseGuides("LIGHTNING").single().title)
        assertEquals(fieldGuides, browseGuides(""))
        assertTrue(browseGuides("no match 8689").isEmpty())
    }
}
