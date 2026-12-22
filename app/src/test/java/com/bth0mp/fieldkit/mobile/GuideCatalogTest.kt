package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class GuideCatalogTest {
    private val lines = File("src/main/assets/guides.tsv").readLines().filter { it.isNotBlank() }
    private val guides = parseGuides(lines.asSequence())

    @Test fun theBundledListParsesAndEveryGuideCanBeKept() {
        assertTrue(guides.isNotEmpty())
        assertEquals(lines.size, guides.size)
        for (unique in listOf<(Guide) -> String>({ it.id }, { it.sha }, { it.shelfId }, { it.url })) {
            assertEquals(guides.size, guides.map(unique).toSet().size)
        }
        for (guide in guides) {
            assertTrue(guide.url, guide.url.startsWith("https://"))
            assertTrue(guide.id, guide.bytes in 1..PDF_BYTES)
            assertTrue(guide.title, pdfTitle(guide.shelfTitle) && guide.shelfTitle == guide.shelfTitle.trim())
            assertTrue(guide.id, guide.title.isNotBlank() && guide.host.isNotBlank() && guide.year > 1800 && guide.pages > 0)
        }
    }

    // The licence proof is kept per guide. A guide added to the app without it must not pass.
    @Test fun everyGuideHasItsLicenceEvidence() {
        val sources = File("../docs/guide-sources.json").readText()
        for (guide in guides) {
            assertTrue(guide.id, "\"${guide.id}\"" in sources)
            assertTrue(guide.id, "\"${guide.sha}\"" in sources)
        }
    }

    @Test fun badLinesAreRefused() {
        val good = lines.first().split('\t')
        for ((column, value) in listOf(6 to "photo", 7 to "${PDF_BYTES + 1}", 8 to "abc", 9 to "http://example.org/a.pdf")) {
            val bad = good.toMutableList().also { it[column] = value }.joinToString("\t")
            assertThrows(IllegalArgumentException::class.java) { parseGuides(sequenceOf(bad)) }
        }
    }

    @Test fun titlesBecomeSafeShelfNames() {
        assertEquals("Chapter 10 Gully Treatment", shelfTitle("Chapter 10: Gully Treatment"))
        assertEquals("Guide", shelfTitle("?!/"))
        assertEquals("a".repeat(47), shelfTitle("a".repeat(47) + " b"))
        assertFalse('/' in shelfTitle("../up"))
    }

    @Test fun allWordsMustMatchAcrossTitlePublisherAndCategory() {
        val bees = Guide("a", "Beekeeping for Beginners", "Animals and farming", "USDA", 1974, 12, false, 5,
            "1".repeat(64), "https://example.org/a.pdf")
        val water = bees.copy(id = "b", title = "Emergency Water", category = "Water and sanitation", publisher = "FEMA")
        val all = listOf(bees, water)
        assertEquals(all, findGuides(all, "  "))
        assertEquals(listOf(bees), findGuides(all, "FARMING usda bee"))
        assertTrue(findGuides(all, "bee fema").isEmpty())
        assertEquals(listOf(water), findGuides(all, "", "Water and sanitation"))
        assertTrue(findGuides(all, "bee", "Water and sanitation").isEmpty())
    }
}
