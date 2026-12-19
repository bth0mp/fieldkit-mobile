package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VaultEraseTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun eraseNeedsTheTypedWord() {
        assertTrue(eraseConfirmed("ERASE"))
        assertTrue(eraseConfirmed(" ERASE "))
        assertFalse(eraseConfirmed("erase"))
        assertFalse(eraseConfirmed("ERASE ALL"))
        assertFalse(eraseConfirmed(""))
    }

    @Test fun vaultFilesAreOnlyTheCopiesAndTheStagedWrite() {
        assertEquals(listOf("records", "pending"), vaultFiles(File("private-v1")).map { it.name })
    }

    @Test fun eraseRemovesOnlyTheVaultFilesAndThenTheKey() {
        val root = folder.newFolder("private-v1")
        File(root, "records").writeText("copies")
        File(root, "pending").writeText("stage")
        val notes = File(folder.root, "notebook.db").apply { writeText("notes") }
        val filesLeftWhenKeyDeleted = mutableListOf<Boolean>()
        eraseVault(root) { filesLeftWhenKeyDeleted += File(root, "records").exists() }
        assertEquals(listOf(false), filesLeftWhenKeyDeleted)
        assertFalse(File(root, "records").exists())
        assertFalse(File(root, "pending").exists())
        assertEquals("notes", notes.readText())
    }

    @Test fun keyIsKeptWhenAVaultFileCannotBeRemoved() {
        val root = folder.newFolder("private-v1")
        File(root, "records").mkdirs()
        File(root, "records/stuck").writeText("x")
        var keyDeleted = false
        assertTrue(runCatching { eraseVault(root) { keyDeleted = true } }.isFailure)
        assertFalse(keyDeleted)
    }
}
