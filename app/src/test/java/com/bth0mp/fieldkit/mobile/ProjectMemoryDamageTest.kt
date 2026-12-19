package com.bth0mp.fieldkit.mobile

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ProjectMemoryDamageTest {
    private val red = ProjectFact("Gate is red", "survey", 200)

    @Test fun unreadableProjectFilesAreListedApartAndRemovedOnlyWhenUnreadable() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            ProjectMemory(root, "A").replace(emptyList(), listOf(red))
            val dir = File(root, "project-memory-v1")
            val junk = File(dir, "junk").apply { writeText("not memory") }
            val scan = ProjectMemory.scan(root)
            assertEquals(listOf("A"), scan.projects)
            assertEquals(listOf(junk), scan.damaged)
            assertTrue(runCatching { ProjectMemory.removeDamaged(root, File(dir, fingerprint("A"))) }.isFailure)
            ProjectMemory.removeDamaged(root, junk)
            assertTrue(ProjectMemory.scan(root).damaged.isEmpty())
            assertEquals(listOf(red), ProjectMemory(root, "A").load(0))
        } finally { root.deleteRecursively() }
    }

    // The project name is at the start of the file. A file that is cut after it cannot be opened either.
    @Test fun aFileWithAReadableNameAndUnreadableFactsIsListedAsDamaged() {
        val root = Files.createTempDirectory("facts").toFile()
        try {
            ProjectMemory(root, "A").replace(emptyList(), listOf(red))
            ProjectMemory(root, "B").replace(emptyList(), listOf(red))
            val cut = File(File(root, "project-memory-v1"), fingerprint("B"))
            cut.writeBytes(cut.readBytes().copyOf(cut.length().toInt() - 3))
            val scan = ProjectMemory.scan(root)
            assertEquals(listOf("A"), scan.projects)
            assertEquals(listOf(cut), scan.damaged)
            ProjectMemory.removeDamaged(root, cut)
            assertEquals(listOf("A"), ProjectMemory.scan(root).projects)
            assertTrue(ProjectMemory(root, "B").load(0).isEmpty())
        } finally { root.deleteRecursively() }
    }
}
