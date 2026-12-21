package com.bth0mp.fieldkit.mobile

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal const val ITEM_LIMIT = 1_048_576
internal const val ARCHIVE_LIMIT = 2 * ITEM_LIMIT + 32_768
internal const val SESSION_SECONDS = 120
internal const val PASSPHRASE_MIN = 12
internal const val PASSPHRASE_MAX = 128
internal fun passphraseLengthOk(length: Int) = length in PASSPHRASE_MIN..PASSPHRASE_MAX

internal class VaultLease(private val now: () -> Long) {
    private val start = now()
    @Volatile private var closed = false
    val live get() = !closed && now() - start in 0L until SESSION_SECONDS * 1000L
    fun checkLive() = check(live)
    private val commitGate = Any()
    fun lock() = synchronized(commitGate) { closed = true }

    // Never take the disk mutex from lock(). Only the atomic rename can delay it.
    fun publish(stage: java.nio.file.Path, live: java.nio.file.Path) {
        synchronized(commitGate) {
            checkLive()
            Files.move(stage, live, ATOMIC_MOVE)
        }
    }

    // Delivery and activity lock both run on the main thread.
    fun <T> deliverIfLive(result: T, accept: (T) -> Unit) {
        if (live) accept(result)
    }
}

internal data class VaultItem(val title: String, val note: Boolean, val bytes: ByteArray) {
    init {
        require(title.isNotBlank() && title.length <= 120 && Charsets.UTF_8.newEncoder().canEncode(title))
        require(title.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() })
        require(bytes.size in 1..ITEM_LIMIT)
        if (note) require(bytes.size <= MAX_LENGTH * 4 && canSave(bytes.decodeToString(throwOnInvalidSequence = true)))
    }
}

internal fun readVaultBytes(input: InputStream, limit: Int, checkLive: () -> Unit = {}): ByteArray {
    val result = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        checkLive()
        val size = input.read(chunk)
        if (size < 0) break
        require(size > 0 && size <= limit - result.size())
        result.write(chunk, 0, size)
    }
    require(result.size() > 0)
    return result.toByteArray()
}

internal fun readVaultFile(input: InputStream, declared: Long?, checkLive: () -> Unit): ByteArray {
    require(declared == null || declared in 1L..ITEM_LIMIT.toLong())
    val bytes = readVaultBytes(input, ITEM_LIMIT, checkLive)
    require(declared == null || declared == bytes.size.toLong())
    return bytes
}

private fun validate(items: List<VaultItem>) {
    require(items.size in 1..48 && items.sumOf { it.bytes.size } <= 2 * ITEM_LIMIT)
    require(items.distinctBy { it.title.lowercase() }.size == items.size)
}

// Use the same deterministic resolution for review and commit. Titles are never paths.
internal fun resolveCopies(existing: List<VaultItem>, incoming: List<VaultItem>): List<VaultItem> {
    require(incoming.isNotEmpty())
    val used = existing.mapTo(mutableSetOf()) { it.title.lowercase() }
    return incoming.map { item ->
        var title = item.title
        var number = 2
        while (!used.add(title.lowercase())) {
            title = item.title.take(108).trimEnd { it.isHighSurrogate() } + " ($number)"
            number++
        }
        if (title == item.title) item else item.copy(title = title)
    }.also { validate(existing + it) }
}

private fun pack(items: List<VaultItem>): ByteArray {
    validate(items)
    val buffer = ByteArrayOutputStream()
    DataOutputStream(buffer).use { out ->
        out.writeInt(items.size)
        for (item in items) {
            out.writeUTF(item.title)
            out.writeBoolean(item.note)
            out.writeInt(item.bytes.size)
            out.write(item.bytes)
        }
    }
    return buffer.toByteArray()
}

private fun unpack(bytes: ByteArray): List<VaultItem> = DataInputStream(bytes.inputStream()).use { input ->
    val count = input.readInt().also { require(it in 1..48) }
    List(count) {
        val title = input.readUTF()
        val type = input.readUnsignedByte().also { require(it <= 1) }
        val length = input.readInt().also { require(it in 1..minOf(ITEM_LIMIT, input.available())) }
        VaultItem(title, type == 1, ByteArray(length).also { input.readFully(it) })
    }.also { require(input.available() == 0); validate(it) }
}

private val deviceHeader = "FK-local-1".toByteArray()
private const val TRANSFORM = "AES/GCM/NoPadding"

private fun seal(items: List<VaultItem>, key: SecretKey, header: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(TRANSFORM)
    cipher.init(Cipher.ENCRYPT_MODE, key) // AndroidKeyStore requires provider-generated IVs.
    val iv = cipher.iv.also { require(it.size == 12) }
    cipher.updateAAD(header)
    val clear = pack(items)
    return try { header + iv + cipher.doFinal(clear) } finally { clear.fill(0) }
}

private fun unseal(data: ByteArray, key: SecretKey, header: ByteArray): List<VaultItem> {
    val offset = header.size + 12
    require(data.size in (offset + 16)..ARCHIVE_LIMIT && data.copyOf(header.size).contentEquals(header))
    val cipher = Cipher.getInstance(TRANSFORM)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, data, header.size, 12))
    cipher.updateAAD(header)
    val clear = cipher.doFinal(data, offset, data.size - offset)
    return try { unpack(clear) } finally { clear.fill(0) }
}

internal object VaultBackup {
    private val version = "FK-portable-1".toByteArray()

    private fun derive(password: CharArray, salt: ByteArray): SecretKey {
        require(passphraseLengthOk(password.size))
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(bytes, "AES") } finally { bytes.fill(0) }
        } finally { spec.clearPassword() }
    }

    fun export(items: List<VaultItem>, password: CharArray): ByteArray {
        validate(items)
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return seal(items, derive(password, salt), version + salt)
    }

    fun preview(data: ByteArray, password: CharArray): List<VaultItem> {
        require(data.size in (version.size + 44)..ARCHIVE_LIMIT && data.copyOf(version.size).contentEquals(version))
        val salt = data.copyOfRange(version.size, version.size + 16)
        return unseal(data, derive(password, salt), version + salt)
    }
}

internal class VaultSnapshot(private val records: List<VaultItem>, internal val revision: ByteArray?,
                             private val checkLive: () -> Unit) {
    val items: List<VaultItem> get() { checkLive(); return records }
}

// One bounded snapshot, one app process. Never create a replacement key to open an existing vault.
internal class VaultDisk(root: File, private val key: () -> SecretKey, private val lease: VaultLease,
                         private val afterSync: (File) -> Unit = {}, private val checkDevice: () -> Unit = {}) {
    private val checkLive: () -> Unit = { lease.checkLive(); checkDevice() }
    private val live = File(root, "records")
    private val stage = File(root, "pending")
    private companion object { val mutex = Any() }

    private fun bytes(file: File) = file.inputStream().use { readVaultBytes(it, ARCHIVE_LIMIT, checkLive) }

    fun read(): VaultSnapshot = synchronized(mutex) {
        checkLive()
        Files.deleteIfExists(stage.toPath())
        val encrypted = if (Files.notExists(live.toPath())) null else bytes(live)
        val deviceKey = key()
        val records = encrypted?.let { unseal(it, deviceKey, deviceHeader) } ?: emptyList()
        checkLive()
        VaultSnapshot(records, encrypted, checkLive)
    }

    fun append(base: VaultSnapshot, incoming: List<VaultItem>): VaultSnapshot = synchronized(mutex) {
        val current = read()
        check(current.revision.contentEquals(base.revision))
        val merged = current.items + resolveCopies(current.items, incoming)
        val encrypted = seal(merged, key(), deviceHeader)
        try {
            checkLive()
            stage.outputStream().use { it.write(encrypted); it.fd.sync() }
            afterSync(stage)
            val staged = bytes(stage)
            check(staged.contentEquals(encrypted))
            val verified = unseal(staged, key(), deviceHeader)
            check(verified.size == merged.size && verified.indices.all { i ->
                val a = verified[i]; val b = merged[i]
                a.title == b.title && a.note == b.note && a.bytes.contentEquals(b.bytes)
            })
            checkLive()
            lease.publish(stage.toPath(), live.toPath())
            VaultSnapshot(verified, staged, checkLive)
        } finally { stage.delete() }
    }
}
