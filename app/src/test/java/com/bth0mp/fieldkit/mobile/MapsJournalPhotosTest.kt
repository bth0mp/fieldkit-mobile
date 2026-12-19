package com.bth0mp.fieldkit.mobile

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MapsJournalPhotosTest {
    @get:Rule val folder = TemporaryFolder()

    private fun photo(seed: Int) = MapPhoto(2, 2, ByteArray(12) { (it + seed).toByte() })
    private fun place(name: String, photo: MapPhoto? = null) = MapPlace(name, "1,2", 100L, photo = photo)
    private fun bytes(journal: MapJournal) = ByteArrayOutputStream().also { journal.write(it) }.toByteArray()

    @Test fun journalHoldsOnlyPhotoNamesAndTheFileHoldsThePixels() {
        val store = PhotoStore(folder.newFolder("photos"))
        val big = MapPhoto(512, 512, ByteArray(512 * 512 * 3) { 7 })
        val journal = MapJournal(listOf(place("Camp", big)), listOf(0))
        assertEquals(1, store.ensure(listOf(big)))
        assertTrue(bytes(journal).size < 1_000)
        assertEquals(8 + 512 * 512 * 3, store.file(big.key).length().toInt())
    }

    @Test fun editingTextWritesNoPhotoAgain() {
        val store = PhotoStore(folder.newFolder("photos"))
        val kept = photo(1)
        val journal = MapJournal(listOf(place("Camp", kept)), listOf(0))
        assertEquals(1, store.ensure(listOf(kept)))
        val edited = journal.update(0, journal.places[0].copy(name = "Camp two"))
        assertEquals(0, store.ensure(edited.places.mapNotNull { it.photo }))
    }

    @Test fun oldJournalWithEmbeddedPhotoLoadsAndIsConvertedOnSave() {
        val old = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).apply {
                writeUTF("FK journal 1")
                writeByte(1)
                writeUTF("Camp"); writeUTF("1,2"); writeLong(100L); writeBoolean(false)
                writeByte(1); writeLong(42L)
                writeBoolean(true); writeInt(2); writeInt(2); write(ByteArray(12) { (it + 1).toByte() })
                writeByte(1); writeByte(0)
                flush()
            }
        }.toByteArray()
        val store = PhotoStore(folder.newFolder("photos"))
        val loaded = MapJournal.read(old.inputStream(), store)
        val photo = loaded.places[0].photo!!
        assertArrayEquals(ByteArray(12) { (it + 1).toByte() }, photo.rgb)
        assertEquals(listOf(42L), loaded.places[0].notes)
        assertFalse(store.file(photo.key).exists())
        assertEquals(1, store.ensure(loaded.places.mapNotNull { it.photo }))
        val converted = bytes(loaded)
        assertEquals("FK journal 2", java.io.DataInputStream(converted.inputStream()).readUTF())
        assertArrayEquals(photo.rgb, MapJournal.read(converted.inputStream(), store).places[0].photo!!.rgb)
    }

    @Test fun removingAPlaceDropsItsPhotoKeyAndItsFileIsDeleted() {
        val store = PhotoStore(folder.newFolder("photos"))
        val gone = photo(5)
        val before = MapJournal(listOf(place("Camp", gone), place("Gate")), listOf(0, 1))
        assertEquals(1, store.ensure(listOf(gone)))
        val dropped = droppedPhotoKeys(before, before.remove(0))
        assertEquals(listOf(gone.key), dropped)
        dropped.forEach(store::delete)
        assertFalse(store.file(gone.key).exists())
    }

    @Test fun missingPhotoFileLeavesThePlaceWithoutItsPhoto() {
        val store = PhotoStore(folder.newFolder("photos"))
        val lost = photo(3)
        val written = bytes(MapJournal(listOf(place("Camp", lost)), listOf(0)))
        val loaded = MapJournal.read(written.inputStream(), store)
        assertEquals("Camp", loaded.places[0].name)
        assertNull(loaded.places[0].photo)
        assertEquals(1, store.lost)
    }

    @Test fun photoNamesMustBeSafeFileNames() {
        assertThrows(IllegalArgumentException::class.java) { MapPhoto(1, 1, ByteArray(3), "../escape") }
    }
}
