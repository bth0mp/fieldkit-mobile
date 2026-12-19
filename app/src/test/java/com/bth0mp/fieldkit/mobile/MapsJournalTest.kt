package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MapsJournalTest {
    @get:Rule val folder = TemporaryFolder()
    private val a = MapPlace("secret 12.3", "0,179.9", 123456L, notes = listOf(42L),
        photo = MapPhoto(2, 1, "Exif!!".toByteArray()))
    private val b = MapPlace("Camp", "0,-179.9", 456789L, 10f)
    private val journal = MapJournal(listOf(a,b), listOf(0,1))

    @Test fun manualAndSnapshotValidation() {
        for (bad in listOf("NaN,0", "91,0", "0,-181", "0,1e2", "1,2,3"))
            assertThrows(IllegalArgumentException::class.java) { a.copy(point = bad) }
        assertThrows(IllegalArgumentException::class.java) { a.copy(name = " ") }
        assertThrows(IllegalArgumentException::class.java) { a.copy(accuracy = Float.NaN) }
        assertTrue(freshMapFix(1, 30001))
        assertFalse(freshMapFix(1, 30002))
        assertFalse(freshMapFix(500, 499))
        assertEquals(90.0, journal.leg(1)!!.trueDegrees!!, 0.01)
        assertEquals(22.24, journal.leg(1)!!.km, 0.02)
    }

    @Test fun orderedLinksAndCopySurviveReload() {
        val store = PhotoStore(folder.newFolder("photos"))
        store.ensure(listOf(a.photo!!))
        val bytes = ByteArrayOutputStream().also { journal.move(1,0).write(it) }.toByteArray()
        val loaded = MapJournal.read(bytes.inputStream(), store)
        assertEquals(listOf(1,0), loaded.route)
        assertEquals(270.0, loaded.leg(1)!!.trueDegrees!!, 0.01)
        assertEquals(listOf(42L), loaded.places.first().notes)
        assertArrayEquals(a.photo!!.rgb, loaded.places.first().photo!!.rgb)
        assertEquals(listOf(0), loaded.remove(0).route)
        assertThrows(Exception::class.java) { MapJournal.read(bytes.dropLast(1).toByteArray().inputStream()) }
        assertThrows(IllegalArgumentException::class.java) { journal.copy(route = listOf(-1)) }
    }

    @Test fun snapshotSaveDoesNotConsumeManualDraft() {
        val draft = MapDraft("North gate", "10,20")
        assertEquals(draft, draft.afterSaving(b.copy(name = draft.name)))
        assertEquals(MapDraft(), draft.afterSaving(a.copy(name = draft.name, point = draft.point)))
        assertEquals(draft, draft.afterSaving(a))
    }

    @Test fun exportIsAnAllowList() {
        assertEquals("Field journal\nStop 1: 1 notes, 1 photo\nStop 2: 0 notes, 0 photo\n", journal.export())
        val precise = journal.export(true)
        assertTrue(precise.contains(a.point))
        for (token in listOf("secret", "Camp", "42", "Exif", "123456")) assertFalse(precise.contains(token))
    }
}
