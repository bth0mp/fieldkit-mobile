package com.bth0mp.fieldkit.mobile

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LiteRtCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val model = catalog.first { it.name == "SmolLM2 360M" }
    private val other = catalog.first { it.name == "SmolLM2 135M" }

    @Test fun cacheOfTheModelIsFoundByItsFileAndSuffixOnly() {
        val cache = folder.newFolder("cache")
        val mine = File(cache, "${model.key}_a1b2.xnnpack_cache").apply { writeBytes(ByteArray(10)) }
        File(cache, "${other.key}_c3d4.xnnpack_cache").writeBytes(ByteArray(7))
        File(cache, "scan-input").mkdirs()
        File(cache, "${model.key}.notes").writeText("keep")
        assertEquals(listOf(mine), model.liteRtCaches(cache))
        assertEquals(10L, model.liteRtCaches(cache).sumOf { it.length() })
    }

    @Test fun removingAModelDeletesOnlyItsCache() {
        val root = folder.newFolder("models")
        val cache = folder.newFolder("cache")
        model.location(root).writeBytes(ByteArray(4))
        File(cache, "${model.key}_a1b2.xnnpack_cache").writeBytes(ByteArray(10))
        val kept = File(cache, "${other.key}_c3d4.xnnpack_cache").apply { writeBytes(ByteArray(7)) }
        val notes = File(cache, "${model.key}.notes").apply { writeText("keep") }
        assertEquals(ModelRemoval.Removed, model.remove(root, cache))
        assertTrue(model.liteRtCaches(cache).isEmpty())
        assertFalse(model.location(root).exists())
        assertTrue(kept.isFile)
        assertTrue(notes.isFile)
    }

    // A cache can be built again, a model file cannot. The cache goes first, and a cache that cannot be
    // deleted leaves the model installed, so the removal can be tried again.
    @Test fun aCacheThatCannotBeDeletedLeavesTheModelInstalled() {
        val root = folder.newFolder("models")
        val cache = folder.newFolder("cache")
        val file = model.location(root).apply { writeBytes(ByteArray(4)) }
        val stuck = File(cache, "${model.key}_a1b2.xnnpack_cache").apply { writeBytes(ByteArray(10)) }
        val kept = File(cache, "${other.key}_c3d4.xnnpack_cache").apply { writeBytes(ByteArray(7)) }
        assertEquals(ModelRemoval.CacheLeft, model.remove(root, cache) { it != stuck && it.delete() })
        assertTrue(file.isFile)
        assertTrue(stuck.isFile)
        assertEquals(ModelRemoval.ModelLeft, model.remove(root, cache) { it != file && it.delete() })
        assertTrue(file.isFile)
        assertEquals(ModelRemoval.Removed, model.remove(root, cache))
        assertFalse(file.exists())
        assertTrue(kept.isFile)
    }

    // One listing of the cache folder gives the figure for every installed model.
    @Test fun cacheSizesAreReadInOnePass() {
        val cache = folder.newFolder("cache")
        File(cache, "${model.key}_a1b2.xnnpack_cache").writeBytes(ByteArray(10))
        File(cache, "${model.key}_e5f6.xnnpack_cache").writeBytes(ByteArray(5))
        File(cache, "${model.key}.notes").writeText("keep")
        assertEquals(mapOf(model.key to 15L), liteRtCacheSizes(cache, listOf(model, other)))
        assertEquals(emptyMap<String, Long>(), liteRtCacheSizes(File(folder.root, "no-such-cache"), listOf(model)))
    }

    @Test fun missingCacheFolderIsNotAnError() {
        val absent = File(folder.root, "no-such-cache")
        assertTrue(model.liteRtCaches(absent).isEmpty())
        val root = folder.newFolder("models")
        model.location(root).writeBytes(ByteArray(4))
        assertEquals(ModelRemoval.Removed, model.remove(root, absent))
    }
}
