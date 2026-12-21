package com.bth0mp.fieldkit.mobile

import java.io.DataInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object NoteTransfer {
    // v1: authenticated FKNT + version + salt + nonce, then UTF-8 ciphertext and tag (one note).
    // v2: the same header with version 2, then a count and length-prefixed notes (the whole notebook).
    private val prefix = byteArrayOf(70, 75, 78, 84, 1)
    private val manyPrefix = byteArrayOf(70, 75, 78, 84, 2)
    private const val HEADER = 5 + 16 + 12
    private const val TAG = 16
    private const val MAX_BYTES = HEADER + MAX_LENGTH * 3 + TAG
    private const val MAX_MANY_BYTES = HEADER + 4 + NOTE_LIMIT * (4 + MAX_LENGTH * 3) + TAG
    const val MAX_PASSWORD = 256

    private fun valid(password: CharArray) =
        password.size in 1..MAX_PASSWORD && password.any { !it.isWhitespace() }

    // Export follows the vault's passphrase rule, and refuses text that UTF-8 cannot hold, as the vault does.
    // Import still opens files made with shorter ones.
    private fun exportable(password: CharArray) = passphraseLengthOk(password.size) && valid(password) &&
        Charsets.UTF_8.newEncoder().canEncode(CharBuffer.wrap(password))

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

    fun encryptAll(bodies: List<String>, password: CharArray): ByteArray {
        require(bodies.size in 1..NOTE_LIMIT && bodies.all(::canSave) && exportable(password))
        val header = ByteArray(HEADER).also { SecureRandom().nextBytes(it) }
        manyPrefix.copyInto(header)
        val cipher = cipher(Cipher.ENCRYPT_MODE, header, password)
        val encoded = bodies.map { it.encodeToByteArray(throwOnInvalidSequence = true) }
        val plain = ByteBuffer.allocate(4 + encoded.sumOf { 4 + it.size })
        plain.putInt(encoded.size)
        for (bytes in encoded) plain.putInt(bytes.size).put(bytes)
        return try {
            header + cipher.doFinal(plain.array())
        } finally {
            plain.array().fill(0)
            encoded.forEach { it.fill(0) }
        }
    }

    // Reads either version. A version 1 file always gives one note.
    fun open(input: InputStream, password: CharArray): List<String> {
        val bytes = readBounded(input, MAX_MANY_BYTES)
        return when {
            bytes.copyOf(prefix.size).contentEquals(prefix) -> listOf(decrypt(bytes.inputStream(), password))
            bytes.copyOf(manyPrefix.size).contentEquals(manyPrefix) -> openMany(bytes, password)
            else -> throw IllegalArgumentException("Unknown notebook file")
        }
    }

    private fun openMany(bytes: ByteArray, password: CharArray): List<String> {
        require(bytes.size in (HEADER + 4 + TAG)..MAX_MANY_BYTES)
        val cipher = cipher(Cipher.DECRYPT_MODE, bytes.copyOf(HEADER), password)
        val plain = cipher.doFinal(bytes, HEADER, bytes.size - HEADER)
        return try {
            val data = DataInputStream(plain.inputStream())
            val count = data.readInt()
            require(count in 1..NOTE_LIMIT)
            List(count) {
                val length = data.readInt()
                require(length in 1..MAX_LENGTH * 3)
                val text = ByteArray(length).also { data.readFully(it) }
                text.decodeToString(throwOnInvalidSequence = true).also { require(canSave(it)) }
            }.also { require(data.read() == -1) }
        } finally {
            plain.fill(0)
        }
    }

    // Reads at most limit bytes. One more is read, so an oversized file is refused rather than cut short.
    private fun readBounded(input: InputStream, limit: Int): ByteArray {
        val bytes = ByteArray(limit + 1)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count == -1) break
            require(count > 0)
            size += count
        }
        require(size <= limit)
        return bytes.copyOf(size)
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
