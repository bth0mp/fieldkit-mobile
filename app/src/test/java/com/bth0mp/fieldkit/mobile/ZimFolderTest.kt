package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test

class ZimFolderTest {
    @Test fun partialScansNeverDiscardUnseenIndexes() {
        val saved = setOf("old", "keep")
        val visible = setOf("keep", "new")
        assertEquals(saved + visible, trackedZims(saved, visible, truncated = true))
        assertEquals(visible, trackedZims(saved, visible, truncated = false))
        assertEquals(emptySet<String>(), trackedZims(saved, emptySet(), truncated = false))
    }
    @Test fun onlyWholeZimsAndDistinctIds() {
        val rows = listOf(ZimEntry("A", "Wiki.ZIM"), ZimEntry("A", "dup.zim"), ZimEntry("B", "file.zimaa"),
            ZimEntry("C", "dir.zim", true), ZimEntry("D", "../bad.zim"), ZimEntry("E", "a.zim"), ZimEntry("", "bad.zim"))
        assertEquals(listOf("E", "A"), scanZims(rows.asSequence()).books.map { it.id })
    }
    @Test fun refreshReplacesRatherThanAppendsAndBoundsLargeFolders() {
        val files = (1..257).map { ZimEntry("$it", "$it.zim") }
        val full = scanZims(files.asSequence())
        assertTrue(full.truncated)
        assertEquals(256, full.books.size)
        val empty = scanZims(emptySequence())
        assertFalse(empty.truncated)
        assertTrue(empty.books.isEmpty())
        assertEquals(listOf(files.last()), scanZims(files.takeLast(1).asSequence()).books)
    }
}
