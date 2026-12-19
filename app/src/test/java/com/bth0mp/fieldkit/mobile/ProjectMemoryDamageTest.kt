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
}
