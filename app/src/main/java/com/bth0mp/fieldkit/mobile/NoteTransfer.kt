package com.bth0mp.fieldkit.mobile

import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object NoteTransfer {
    // v1: authenticated FKNT + version + salt + nonce, then UTF-8 ciphertext and tag.
    private val prefix = byteArrayOf(70, 75, 78, 84, 1)
    private const val HEADER = 5 + 16 + 12
    private const val TAG = 16
    private const val MAX_BYTES = HEADER + MAX_LENGTH * 3 + TAG
    const val MAX_PASSWORD = 256

    private fun valid(password: CharArray) =
        password.size in 1..MAX_PASSWORD && password.any { !it.isWhitespace() }

    // Export follows the vault's passphrase rule. Import still opens files made with shorter ones.
    private fun exportable(password: CharArray) = passphraseLengthOk(password.size) && valid(password)

    fun confirmed(password: CharArray, repeat: CharArray) = exportable(password) && password.contentEquals(repeat)

    fun encrypt(body: String, password: CharArray): ByteArray {
        require(canSave(body) && exportable(password))
        val header = ByteArray(HEADER).also { SecureRandom().nextBytes(it) }
        prefix.copyInto(header)
        val cipher = cipher(Cipher.ENCRYPT_MODE, header, password)
        val plain = body.encodeToByteArray(throwOnInvalidSequence = true)
        return try {
            header + cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun decrypt(input: InputStream, password: CharArray): String {
        // Do not trust the provider's reported length or allocate from file fields.
        val bytes = ByteArray(MAX_BYTES + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count == -1) break
            require(count > 0)
            size += count
        }
        require(size in (HEADER + TAG + 1)..MAX_BYTES)
        require(bytes.copyOf(prefix.size).contentEquals(prefix))
        val cipher = cipher(Cipher.DECRYPT_MODE, bytes.copyOf(HEADER), password)
        val plain = cipher.doFinal(bytes, HEADER, size - HEADER)
        return try {
            plain.decodeToString(throwOnInvalidSequence = true).also { require(canSave(it)) }
        } finally {
            plain.fill(0)
        }
    }

    // Reads at most one byte past the expected size, so a provider cannot make the check unbounded.
    fun matches(input: InputStream, expected: ByteArray): Boolean {
        val bytes = ByteArray(expected.size + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count == -1) break
            require(count > 0)
            size += count
        }
        return bytes.copyOf(size).contentEquals(expected)
    }

    private fun cipher(mode: Int, header: ByteArray, password: CharArray): Cipher {
        require(valid(password))
        val spec = PBEKeySpec(password, header.copyOfRange(5, 21), 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG * 8, header, 21, 12))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }
}
