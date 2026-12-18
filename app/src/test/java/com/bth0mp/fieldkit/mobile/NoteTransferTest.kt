package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.AEADBadTagException

class NoteTransferTest {
    private val password get() = "synthetic test passphrase 🔐".toCharArray()

    @Test fun roundTripsOneExactNoteWithFreshSaltAndNonce() {
        val body = "  Test 🌲\r\n第二行\n"
        val first = NoteTransfer.encrypt(body, password)
        val second = NoteTransfer.encrypt(body, password)
        assertFalse(first.copyOfRange(5, 21).contentEquals(second.copyOfRange(5, 21)))
        assertFalse(first.copyOfRange(21, 33).contentEquals(second.copyOfRange(21, 33)))
        assertFalse(first.decodeToString().contains(body))
        assertEquals(body, NoteTransfer.decrypt(first.inputStream(), password))
    }

    @Test fun rejectsWrongPasswordAndChangesToEveryRegion() {
        val bytes = NoteTransfer.encrypt("synthetic note", password)
        assertThrows(AEADBadTagException::class.java) {
            NoteTransfer.decrypt(bytes.inputStream(), "other test passphrase".toCharArray())
        }
        for (index in listOf(0, 4, 5, 21, 33, bytes.lastIndex)) {
            val changed = bytes.clone()
            changed[index] = (changed[index].toInt() xor 1).toByte()
            assertThrows(if (index < 5) IllegalArgumentException::class.java else AEADBadTagException::class.java) {
                NoteTransfer.decrypt(changed.inputStream(), password)
            }
        }
        for (bad in listOf(bytes.copyOf(20), bytes.copyOf(bytes.size - 1), bytes + 0.toByte())) {
            assertThrows(Exception::class.java) { NoteTransfer.decrypt(bad.inputStream(), password) }
        }
    }

    @Test fun boundsProviderReadsAndPreservesLargestNote() {
        val body = "界".repeat(MAX_LENGTH)
        val bytes = NoteTransfer.encrypt(body, password)
        assertEquals(body, NoteTransfer.decrypt(bytes.inputStream(), password))
        val oversized = (bytes + ByteArray(100)).inputStream()
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.decrypt(oversized, password) }
        assertEquals(99, oversized.available())
        for (bad in listOf(" ", body + "x")) {
            assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encrypt(bad, password) }
        }
    }

    @Test fun requiresExactConfirmationAndBoundedNonblankPasswords() {
        assertTrue(NoteTransfer.confirmed(password, password))
        assertFalse(NoteTransfer.confirmed(password, password + ' '))
        for (bad in listOf(charArrayOf(), charArrayOf(' '), CharArray(257) { 'a' })) {
            assertFalse(NoteTransfer.confirmed(bad, bad))
            assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encrypt("test", bad) }
        }
    }
}
