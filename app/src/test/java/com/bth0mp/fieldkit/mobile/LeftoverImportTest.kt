package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LeftoverImportTest {
    @get:Rule val folder = TemporaryFolder()
    private val root get() = File(folder.root, "library")

    @Test fun aLeftoverFromAnEarlierRunIsRemoved() {
        root.mkdirs()
        File(root, "guide-old.part").writeText("x")
        CopyFiles.removeLeftovers(root)
        assertFalse(File(root, "guide-old.part").exists())
    }

    @Test fun aFileOwnedByARunningCopyIsKept() {
        root.mkdirs()
        val owned = CopyFiles.create(root)
        try {
            owned.writeText("half a copy")
            CopyFiles.removeLeftovers(root)
            assertTrue("a running copy must keep its temporary file", owned.exists())
            assertEquals("half a copy", owned.readText())
        } finally { CopyFiles.release(owned) }
    }

    @Test fun afterACopyEndsItsFileIsALeftoverAgain() {
        root.mkdirs()
        val owned = CopyFiles.create(root)
        CopyFiles.release(owned)
        assertFalse(owned.exists())
        File(root, owned.name).writeText("stale")
        CopyFiles.removeLeftovers(root)
        assertFalse(File(root, owned.name).exists())
    }

    @Test fun otherNamesAreNeverTouched() {
        root.mkdirs()
        listOf("a.zim", "b.txt", "c.md", "guide-2.md", "other.part").forEach { File(root, it).writeText("x") }
        CopyFiles.removeLeftovers(root)
        assertEquals(setOf("a.zim", "b.txt", "c.md", "guide-2.md", "other.part"), root.list()!!.toSet())
    }
}
