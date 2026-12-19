package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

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

    @Test fun exportNeedsTwelveToOneHundredTwentyEightCharacters() {
        fun phrase(length: Int) = CharArray(length) { 'p' }
        for (length in listOf(1, 11, 129)) {
            assertFalse(NoteTransfer.confirmed(phrase(length), phrase(length)))
            assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encrypt("synthetic note", phrase(length)) }
        }
        for (length in listOf(12, 128)) {
            assertTrue(NoteTransfer.confirmed(phrase(length), phrase(length)))
        }
    }

    @Test fun exportRefusesAPassphraseThatUtf8CannotHold() {
        // A lone surrogate is written as '?', so the file could not be opened with the passphrase that was typed.
        val broken = "synthetic test phrase\uD83D".toCharArray()
        assertFalse(NoteTransfer.confirmed(broken, broken))
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encrypt("synthetic note", broken) }
        val paired = "synthetic test phrase \uD83D\uDD10".toCharArray()
        assertTrue(NoteTransfer.confirmed(paired, paired))
    }

    @Test fun readBackMustMatchTheWrittenFileExactly() {
        val written = byteArrayOf(1, 2, 3)
        assertTrue(NoteTransfer.matches(written.inputStream(), written))
        assertFalse(NoteTransfer.matches(written.copyOf(2).inputStream(), written))
        assertFalse(NoteTransfer.matches((written + 4.toByte()).inputStream(), written))
        assertFalse(NoteTransfer.matches(byteArrayOf(1, 2, 9).inputStream(), written))
        assertFalse(NoteTransfer.matches(ByteArray(0).inputStream(), written))
    }

    @Test fun importStillOpensFilesMadeWithShorterPassphrases() {
        val bytes = legacyFile("synthetic note", "abc".toCharArray())
        assertEquals("synthetic note", NoteTransfer.decrypt(bytes.inputStream(), "abc".toCharArray()))
    }

    @Test fun roundTripsSeveralNotesInOrderAndRefusesEmptyOrOversizedNotebooks() {
        val bodies = listOf("Newest 🌲\r\n第二行", "  middle  ", "oldest")
        assertEquals(bodies, NoteTransfer.open(NoteTransfer.encryptAll(bodies, password).inputStream(), password))
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encryptAll(emptyList(), password) }
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encryptAll(List(101) { "note $it" }, password) }
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encryptAll(listOf("ok", " "), password) }
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.encryptAll(listOf("ok"), "short".toCharArray()) }
    }

    @Test fun openReadsSingleNoteFilesAsOneNote() {
        val current = NoteTransfer.encrypt("synthetic note", password)
        assertEquals(listOf("synthetic note"), NoteTransfer.open(current.inputStream(), password))
        assertEquals(listOf("synthetic note"), NoteTransfer.open(legacyFile("synthetic note", password).inputStream(), password))
    }

    @Test fun wrongPassphraseTruncationAndDamageRefuseEveryNote() {
        val bytes = NoteTransfer.encryptAll(listOf("one", "two"), password)
        assertThrows(AEADBadTagException::class.java) {
            NoteTransfer.open(bytes.inputStream(), "other test passphrase".toCharArray())
        }
        for (bad in listOf(bytes.copyOf(40), bytes.copyOf(bytes.size - 1), bytes.copyOf(bytes.size - 16))) {
            assertThrows(Exception::class.java) { NoteTransfer.open(bad.inputStream(), password) }
        }
        val changed = bytes.clone().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 1).toByte() }
        assertThrows(AEADBadTagException::class.java) { NoteTransfer.open(changed.inputStream(), password) }
        assertThrows(IllegalArgumentException::class.java) { NoteTransfer.open(ByteArray(0).inputStream(), password) }
    }

    @Test fun anEmptyCountShortListOrTrailingByteIsRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            NoteTransfer.open(sealedMany(byteArrayOf(0, 0, 0, 0), password).inputStream(), password)
        }
        val short = byteArrayOf(0, 0, 0, 2, 0, 0, 0, 3) + "one".toByteArray()
        assertThrows(Exception::class.java) { NoteTransfer.open(sealedMany(short, password).inputStream(), password) }
        val trailing = byteArrayOf(0, 0, 0, 1, 0, 0, 0, 3) + "one".toByteArray() + byteArrayOf(9)
        assertThrows(IllegalArgumentException::class.java) {
            NoteTransfer.open(sealedMany(trailing, password).inputStream(), password)
        }
        val valid = byteArrayOf(0, 0, 0, 1, 0, 0, 0, 3) + "one".toByteArray()
        assertEquals(listOf("one"), NoteTransfer.open(sealedMany(valid, password).inputStream(), password))
    }

    // The version 2 layout with a chosen plaintext, so the reader's refusals can be tested.
    private fun sealedMany(plain: ByteArray, passphrase: CharArray): ByteArray {
        val header = ByteArray(33).also { SecureRandom().nextBytes(it) }
        byteArrayOf(70, 75, 78, 84, 2).copyInto(header)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(passphrase, header.copyOfRange(5, 21), 600_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header, 21, 12))
        cipher.updateAAD(header)
        return header + cipher.doFinal(plain)
    }

    // The same version 1 layout as NoteTransfer.encrypt, written without the export length rule.
    private fun legacyFile(body: String, passphrase: CharArray): ByteArray {
        val header = ByteArray(33).also { SecureRandom().nextBytes(it) }
        byteArrayOf(70, 75, 78, 84, 1).copyInto(header)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(passphrase, header.copyOfRange(5, 21), 600_000, 256)).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header, 21, 12))
        cipher.updateAAD(header)
        return header + cipher.doFinal(body.encodeToByteArray())
    }
}
