package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DiscoveryTest {
    @Test fun launcherUsesAnAdaptiveFireMarkWithAThemedVariant() {
        val xml = File("src/main/res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertTrue(xml.contains("@drawable/hearth_mark"))
        assertTrue(File("src/main/res/mipmap-anydpi-v33/ic_launcher.xml").readText().contains("<monochrome"))
    }

    @Test fun browserOffersLocalSortsAndAnExplicitHubAction() {
        val screen = File("src/main/java/com/bth0mp/fieldkit/mobile/ModelBrowser.kt").readText()
        assertTrue(screen.contains("DiscoveryControls("))
        assertTrue(screen.contains("Search Hugging Face"))
    }

    @Test fun rankByTheRequestedSignalAndKeepUnknownsLast() {
        val a = Popularity(9000, 33, 2, "2024-07-01")
        val b = Popularity(40, 100, 8, "2023-06-08")
        val c = Popularity(20, 200, 1, "2025-01-01")
        val entries = listOf(null, a, b, c)
        assertEquals(entries, entries.ranked(Ranking.Smart) { it })
        assertEquals(listOf(b,a,c,null), entries.ranked(Ranking.Trending) { it })
        assertEquals(listOf(a,b,c,null), entries.ranked(Ranking.Downloads) { it })
        assertEquals(listOf(c,b,a,null), entries.ranked(Ranking.Likes) { it })
        assertEquals(listOf(c,a,b,null), entries.ranked(Ranking.Newest) { it })
        assertTrue(a.caption(Ranking.Downloads).contains("9,000 downloads"))
    }

    @Test fun publisherCountsCoverTheOfflineShelfAndOnlyKnownLanguagesAreMarked() {
        val listed = (catalog + pictureModel + voiceModel + visionFiles).map { it.repo } + exploreModels.map { it.repo }
        assertEquals(listed.toSet(), snapshots.keys)
        assertTrue(snapshots.values.all { it.downloads!! >= 0 && it.likes!! >= 0 && it.trend!! >= 0 })
        assertFalse(multipleLanguages(listOf("en", "en", "text-to-image", "arxiv:123")))
        assertTrue(multipleLanguages(listOf("zh", "en")))
        assertTrue(catalog.filter { it.repo.contains("/Qwen3") }.all { it.matchesModel("multilingual") })
        assertFalse(multilingual("stranger/Qwen3"))
    }

    @Test fun fitsDoesNotIncludeUnknownTightOrUnsupportedFiles() {
        val model = catalog.first()
        assertTrue(model.accepts(BrowseFilter.Fits, true, Fit("Ran here")))
        assertTrue(model.accepts(BrowseFilter.Fits, false, Fit("Likely fits")))
        for (status in listOf("Unknown", "Tight on RAM", "Not enough RAM", "Not enough storage")) {
            assertFalse(model.accepts(BrowseFilter.Fits, false, Fit(status)))
        }
        assertFalse(exploreModels.first().accepts(BrowseFilter.Fits))
        assertEquals("2.6 GB", ramLabel(2_500_000_001L, true))
        assertEquals("2.5 GB", ramLabel(2_500_000_001L))
        assertEquals("Unknown", ramLabel(0))
    }

    @Test fun liveAndOfflineListingsShowTheirDataSourceAndRamCost() {
        val folder = File("src/main/java/com/bth0mp/fieldkit/mobile")
        val browser = File(folder, "ModelBrowser.kt").readText()
        assertTrue(browser.contains("memoryBudget()"))
        assertTrue(browser.contains("snapshotDate"))
        assertTrue(browser.contains("Which model?"))
        val hub = File(folder, "Hub.kt").readText()
        assertTrue(hub.contains("trendingScore") && hub.contains("downloads") && hub.contains("likes"))
    }

    @Test fun pausedDownloadsFollowTheSameRankingAsOtherFiles() {
        val files = listOf(catalog.first(), catalog[2], catalog[1])
        assertEquals(files, files.rankedFiles(Ranking.Smart))
        val expected = files.sortedByDescending { snapshots.getValue(it.repo).downloads }
        assertEquals(expected, files.rankedFiles(Ranking.Downloads))
        val screen = File("src/main/java/com/bth0mp/fieldkit/mobile/ModelBrowser.kt").readText()
        assertTrue(screen.contains("items(paused.rankedFiles(ranking))"))
    }

    @Test fun editingSearchReturnsToTheLocalShelfBeforeChangingTheTerm() {
        val folder = File("src/main/java/com/bth0mp/fieldkit/mobile")
        assertTrue(File(folder, "ModelBrowser.kt").readText().contains("OutlinedTextField(vm.keywords, vm::editSearch"))
        val model = File(folder, "ChatModel.kt").readText()
        val edit = model.substringAfter("fun editSearch(").substringBefore("}")
        assertTrue(edit.contains("clearSearch()") && edit.indexOf("clearSearch()") < edit.indexOf("keywords ="))
        val clear = model.substringAfter("fun clearSearch() {").substringBefore("}")
        assertTrue(clear.contains("lookup?.cancel()") && clear.contains("repos = null"))
    }
}
