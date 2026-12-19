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
        val cache = folder.newFolder("cache")
        File(cache, "${model.key}_a1b2.xnnpack_cache").writeBytes(ByteArray(10))
        val kept = File(cache, "${other.key}_c3d4.xnnpack_cache").apply { writeBytes(ByteArray(7)) }
        val notes = File(cache, "${model.key}.notes").apply { writeText("keep") }
        assertTrue(model.removeLiteRtCaches(cache))
        assertTrue(model.liteRtCaches(cache).isEmpty())
        assertTrue(kept.isFile)
        assertTrue(notes.isFile)
    }

    @Test fun missingCacheFolderIsNotAnError() {
        val absent = File(folder.root, "no-such-cache")
        assertTrue(model.liteRtCaches(absent).isEmpty())
        assertTrue(model.removeLiteRtCaches(absent))
    }
}
