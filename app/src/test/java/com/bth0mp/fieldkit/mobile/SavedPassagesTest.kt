package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SavedPassagesTest {
    @get:Rule val dir = TemporaryFolder()

    @Test fun restartDeduplicationAndConfirmedRemovalUseOnlyBody() {
        val file = dir.newFolder().resolve("copies")
        val store = SavedPassages(file)
        val text = "🌲\ncheck the trail"
        store.save(Passage("content://private/item", text))
        store.save(Passage("another", text))
        assertFalse(file.readText().contains("private"))
        val restored = SavedPassages(file).read().single()
        assertEquals(text, restored.body)
        assertFalse(restored.title.contains("content:"))
        store.save(Passage("other", "second"))
        store.deleteConfirmed(restored)
        assertEquals("second", SavedPassages(file).read().single().body)
    }

    @Test fun fullShelfRefusesToEvictOrAcceptOversizeCopies() {
        val store = SavedPassages(dir.root.resolve("copies"))
        assertTrue(runCatching { store.save(Passage("", "a".repeat(951))) }.isFailure)
        repeat(30) { store.save(Passage("", "copy $it")) }
        assertTrue(runCatching { store.save(Passage("", "extra")) }.isFailure)
        assertEquals(30, store.save(Passage("", "copy 0")).size)
        assertEquals("copy 0", store.read().last().body)
    }

    @Test fun damagedDataIsNotOverwritten() {
        val file = dir.newFile()
        file.writeText("broken")
        assertTrue(runCatching { SavedPassages(file).save(Passage("", "new")) }.isFailure)
        assertEquals("broken", file.readText())
    }
}
