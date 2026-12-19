package com.bth0mp.fieldkit.mobile

import java.io.EOFException
import java.io.IOException
import java.io.UTFDataFormatException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DamagedFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun onlyFormatErrorsCountAsDamage() {
        assertTrue(IllegalArgumentException("bad").isDamage())
        assertTrue(IllegalStateException("bad").isDamage())
        assertTrue(EOFException().isDamage())
        assertTrue(UTFDataFormatException().isDamage())
        assertFalse(IOException("disk").isDamage())
        // A cancelled task is an IllegalStateException by type, and says nothing about the file.
        assertFalse(java.util.concurrent.CancellationException("stopped").isDamage())
        assertFalse(kotlinx.coroutines.CancellationException("stopped").isDamage())
    }

    @Test fun damagedCopyIsKeptBesideTheOriginalUnderANewName() {
        val first = folder.newFile("places.fkj").apply { writeText("bad one") }
        val kept = first.setAside()
        assertFalse(first.exists())
        assertEquals("places.fkj.damaged", kept.name)
        assertEquals("bad one", kept.readText())
        val second = folder.newFile("places.fkj").apply { writeText("bad two") }
        val next = second.setAside()
        assertEquals("places.fkj.damaged-1", next.name)
        assertEquals("bad one", kept.readText())
        assertEquals("bad two", next.readText())
    }
}
