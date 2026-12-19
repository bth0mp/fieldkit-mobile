package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test

// Text taken from an HTML page: words on either side of a paragraph, list item or table cell stay separate words.
class PageTextTest {
    private fun text(html: String) = pageText(readable(html))

    @Test fun blocksWithoutWhitespaceBetweenThemAreSeparateLines() {
        assertEquals("bones\nthere", text("<p>bones</p><p>there</p>"))
        assertEquals("one\ntwo\nthree", text("<ul><li>one</li><li>two</li><li>three</li></ul>"))
        assertEquals("Uses\nIt is used in soap.", text("<h2>Uses</h2>It is used in soap."))
        assertEquals("Intro\nBody", text("<div>Intro</div><div>Body</div>"))
        assertEquals("term\nmeaning", text("<dl><dt>term</dt><dd>meaning</dd></dl>"))
        assertEquals("before\nquoted\nafter", text("before<blockquote>quoted</blockquote>after"))
    }

    @Test fun tableCellsAreSeparatedBySpacesAndRowsByLines() {
        assertEquals("Metal Melts\nIron 1538",
            text("<table><tr><th>Metal</th><th>Melts</th></tr><tr><td>Iron</td><td>1538</td></tr></table>"))
    }

    @Test fun inlineMarkupStillJoins() {
        assertEquals("H2O and CO2", text("<p>H<sub>2</sub>O and CO<sub>2</sub></p>"))
        assertEquals("bolder reuse", text("<p><b>bold</b>er re<span>use</span></p>"))
        assertEquals("a link here", text("<p>a <a href=\"x\">link</a> here</p>"))
    }

    @Test fun textThatAlreadyHadWhitespaceIsUnchanged() {
        assertEquals("a\nb", text("<p>a</p>\n<p>b</p>"))
        assertEquals("a b", text("<p>a</p> <p>b</p>"))
        assertEquals("a\n\nb", text("<p>a</p>\n\n\n\n<p>b</p>"))
        assertEquals("a\nb", text("a<br>b"))
        assertEquals("one two", text("<table><tr><td>one </td><td>two</td></tr></table>"))
        assertEquals("", text("<p></p><div></div>"))
    }

    @Test fun invisibleBreakHintsDoNotSplitAWord() {
        assertEquals("Fe2O3 forms", text("<p>Fe<sub>2</sub>\u200BO<sub>3</sub> forms</p>"))
        assertEquals("hyphenation", text("<p>hy\u00ADphen\u00ADation</p>"))
    }

    @Test fun everyWordOfTheFixtureArticlesIsItsOwnWord() {
        val sample = System.getenv("ZIM_SAMPLE")
        assumeNotNull(sample)
        val archive = Archive(File(sample!!))
        val word = Regex("[\\p{L}\\p{N}]+")
        fun words(text: String) = word.findAll(text.lowercase()).map { it.value }.toSet()
        var pages = 0
        val different = mutableListOf<String>()
        archive.scanTitles("", Int.MAX_VALUE, {}) { item, _ ->
            if (!item.html) return@scanTitles
            pages++
            // Reference: the parser's own block-aware text.
            val reference = words(readable(archive.source(item)).body().text())
            val ours = words(archive.read(item))
            if (ours != reference) different.add("${item.name}: joined=${(ours - reference).take(4)} missing=${(reference - ours).take(4)}")
        }
        assertTrue(pages > 300)
        assertEquals(emptyList<String>(), different)
        val biomass = archive.read(archive.lookup("Biomass").first { it.name == "Biomass" })
        assertFalse(biomass.contains("bonesthere", true))
        assertTrue(indexWords(archive.read(archive.lookup("Iron").first { it.name == "Iron" })).any { it == "fe2o3" })
    }
}
