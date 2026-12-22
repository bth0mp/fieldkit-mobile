package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GuideDirectoryTest {
    @Test fun libraryOffersSitesNotIndividualDownloadsAndRetainsImports() {
        val screen = File("src/main/java/com/bth0mp/fieldkit/mobile/LibraryScreen.kt").readText()
        assertTrue("Missing guide resources", screen.contains("Guide resources"))
        assertFalse(screen.contains("DownloadGuidesSheet"))
        assertTrue(screen.contains("Import guide pack"))
        assertTrue(screen.contains("Link ZIM folder"))
    }

    @Test fun directoryIsSearchableBySiteTopicOrFormatWithoutContactingPublishers() {
        val sheet = File("src/main/java/com/bth0mp/fieldkit/mobile/GuideDirectorySheet.kt").readText()
        assertTrue("Missing local search", sheet.contains("Find("))
        assertTrue(sheet.contains("openResource(site.url)"))
        assertFalse(sheet.contains("openConnection"))
    }

    @Test fun linksLeadToUniqueHttpsCollectionsNotIndividualFiles() {
        assertTrue(guideSites.size >= 20)
        assertTrue(guideSites.distinctBy { it.topic }.size >= 6)
        assertEquals(guideSites.size, guideSites.distinctBy { it.url }.size)
        assertEquals("https://www.trex-arms.com/field-manual-vault", guideSites.first().url)
        guideSites.forEach { site ->
            val uri = java.net.URI(site.url)
            assertEquals("https", uri.scheme)
            assertNull(uri.userInfo)
            assertNull(uri.query)
            assertTrue(site.host.isNotBlank() && site.description.isNotBlank() && site.formats.isNotBlank())
            assertFalse(uri.path.substringAfterLast('.').lowercase() in setOf("pdf", "epub", "zim", "zip", "txt", "md"))
        }
    }

    @get:org.junit.Rule val folder = org.junit.rules.TemporaryFolder()

    @Test fun textSavedByOlderBuildsStillAppearsInSearch() {
        val file = folder.newFile("Storm - NWS.txt")
        file.writeText("Storm\nNational Weather Service · Offline text excerpt\nhttps://www.weather.gov/\n\nBring spare batteries.")
        val passage = searchShelf(listOf(importedText(file)), "batteries").hits.single().read()
        assertTrue(passage.body.contains("Bring spare batteries."))
    }

    @Test fun allWordsCanMatchAcrossFieldsAndInEitherOrder() {
        assertEquals(guideSites, guideMatches("   "))
        assertEquals(guideSites.first(), guideMatches("  EPUB   trex radio ").single())
        assertEquals(guideSites.first(), guideMatches("T.REX   aid").single())
        assertTrue(guideMatches("Hygiene WHO.int").single().name.contains("Sanitation"))
        assertTrue(guideMatches("not-a-match-789").isEmpty())
    }

    @Test fun topicAndSearchAreCombinedWithoutMixingFileTypes() {
        val repair = guideMatches("", "Repair & radio")
        assertTrue(repair.isNotEmpty())
        assertTrue(repair.all { it.topic == "Repair & radio" })
        assertTrue(guideMatches("ZIM", "Repair & radio").isEmpty())
        assertTrue(guideMatches("ZIM").single().readingHint.contains("folder"))
        assertTrue(guideMatches("TXT").single().readingHint.contains("1 MB"))
        assertTrue(guideSites.filter { it.formats.startsWith("PDF") }.all { it.readingHint.contains("PDF reader") })
        assertTrue(guideMatches("EPUB").any { it.readingHint.contains("separate reader") })
    }

    @Test fun directoryAndDocumentationAgree() {
        val guide = File("../docs/guides.md").readText()
        guideSites.forEach { assertTrue(it.name, guide.contains("[${it.name}](${it.url})")) }
    }
}
