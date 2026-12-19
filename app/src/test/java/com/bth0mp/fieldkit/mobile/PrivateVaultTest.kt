package com.bth0mp.fieldkit.mobile

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.InvalidKeyException
import javax.crypto.KeyGenerator

class PrivateVaultTest {
    @get:Rule val temp = TemporaryFolder()
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val local = key()
    private val note = VaultItem("Synthetic title", true, "Disposable record".toByteArray())
    private val file = VaultItem("sample.bin", false, byteArrayOf(0, -1, 3))
    private val password get() = "fixture only password".toCharArray()
    private fun rejected(action: () -> Unit) { assertThrows(Exception::class.java, action) }

    @Test fun lockAndElapsedDeadlineInvalidateHeldReferences() {
        var time = 10L
        val lease = VaultLease { time }
        val disk = VaultDisk(temp.root, { local }, lease)
        val snapshot = disk.append(disk.read(), listOf(note))
        assertEquals(1, snapshot.items.size)
        time += 120_000
        rejected { snapshot.items }
        rejected { disk.read() }
        val next = VaultLease { time }
        val reopened = VaultDisk(temp.root, { local }, next).read()
        assertEquals(note.title, reopened.items.single().title)
        next.lock()
        rejected { reopened.items }
        rejected { next.checkLive() }
    }

    @Test fun encryptedIndexAndAtomicFailuresPreservePriorSnapshotAndOriginal() {
        val root = temp.newFolder()
        val original = temp.newFile().apply { writeBytes(file.bytes) }
        val disk = VaultDisk(root, { local }, VaultLease { 0L })
        val empty = disk.read()
        val first = disk.append(empty, listOf(note))
        val live = root.listFiles()!!.single()
        val prior = live.readBytes()
        assertFalse(prior.decodeToString().contains(note.title))
        assertFalse(prior.decodeToString().contains(note.bytes.decodeToString()))
        rejected { disk.append(empty, listOf(file)) }
        rejected { VaultDisk(root, { throw InvalidKeyException() }, VaultLease { 0L }).read() }
        rejected { VaultDisk(root, { key() }, VaultLease { 0L }).read() }
        for (failure in listOf<(File) -> Unit>(
            { throw IOException("full") }, { it.writeBytes(byteArrayOf(1)) },
            { throw InterruptedException() }
        )) {
            rejected { VaultDisk(root, { local }, VaultLease { 0L }, failure).append(first, listOf(file.copy(bytes = original.readBytes()))) }
            assertArrayEquals(prior, live.readBytes())
            assertArrayEquals(file.bytes, original.readBytes())
            assertEquals(1, root.listFiles()!!.size)
        }
        live.writeBytes(prior.copyOf(prior.size - 1))
        rejected { disk.read() }
    }

    @Test fun portableReviewAcrossKeysAndCollisionResolutionNeverReplaceExisting() {
        val source = VaultDisk(temp.newFolder(), { local }, VaultLease { 0L })
        val entries = source.append(source.read(), listOf(note, file)).items
        val portable = VaultBackup.export(entries, password)
        assertFalse(portable.decodeToString().contains(note.title))
        assertFalse(portable.contentEquals(VaultBackup.export(entries, password)))
        val other = key()
        val root = temp.newFolder()
        val target = VaultDisk(root, { other }, VaultLease { 0L })
        val current = target.append(target.read(), listOf(note.copy(bytes = "Prior".toByteArray())))
        val before = root.listFiles()!!.single().readBytes()
        rejected { VaultBackup.preview(portable, "wrong fixture password".toCharArray()) }
        rejected { VaultBackup.preview(portable.copyOf(portable.size - 1), password) }
        rejected { VaultBackup.preview(portable.clone().apply { this[0]++ }, password) }
        val review = VaultBackup.preview(portable, password)
        assertArrayEquals(before, root.listFiles()!!.single().readBytes())
        rejected { VaultDisk(root, { other }, VaultLease { 0L }, { throw InterruptedException() }).append(current, review) }
        assertArrayEquals(before, root.listFiles()!!.single().readBytes())
        target.append(current, review)
        val restored = target.read().items
        assertEquals(3, restored.map { it.title }.distinct().size)
        assertEquals("Prior", restored.first().bytes.decodeToString())
        assertArrayEquals(note.bytes, restored[1].bytes)
        assertArrayEquals(file.bytes, restored.last().bytes)
        val clean = VaultDisk(temp.newFolder(), { other }, VaultLease { 0L })
        clean.append(clean.read(), review)
        assertArrayEquals(file.bytes, clean.read().items.last().bytes)
    }

    @Test fun lockAfterFinalValidationPreventsPublicationAndStaleDelivery() {
        val lease = VaultLease { 0L }
        val disk = VaultDisk(temp.root, { local }, lease)
        val base = disk.append(disk.read(), listOf(note))
        val prior = File(temp.root, "records").readBytes()
        var staged = false
        var verifying = false
        val interrupted = VaultDisk(temp.root, {
            // The key lookup after sync starts verification of the staged snapshot.
            verifying = staged
            local
        }, lease, afterSync = { staged = true }, checkDevice = {
            // Simulate lock immediately after the last successful validation.
            if (verifying) lease.lock()
        })
        val queued = base.items
        var deliveries = 0
        val callback = { lease.deliverIfLive(queued) { deliveries++ } }
        callback()
        assertEquals(1, deliveries)
        val result = runCatching { interrupted.append(base, listOf(note, file)) }
        assertTrue(verifying)
        assertFalse(lease.live)
        callback()
        assertEquals(1, deliveries)
        assertArrayEquals(prior, File(temp.root, "records").readBytes())
        assertFalse(File(temp.root, "pending").exists())
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertThrows(IllegalStateException::class.java) { base.items }
        val fresh = VaultDisk(temp.root, { local }, VaultLease { 0L })
        assertArrayEquals(note.bytes, fresh.read().items.single().bytes)
    }

    @Test fun lockDuringStagingCancelsAndOrphanCannotBecomeLive() {
        val lease = VaultLease { 0L }
        val disk = VaultDisk(temp.root, { local }, lease, { lease.lock() })
        val empty = disk.read()
        rejected { disk.append(empty, listOf(note)) }
        assertTrue(temp.root.listFiles()!!.isEmpty())
        val fresh = VaultDisk(temp.root, { local }, VaultLease { 0L })
        val saved = fresh.append(fresh.read(), listOf(file))
        val pending = File(temp.root, "pending")
        pending.writeBytes(saved.revision!!.copyOf(10))
        assertArrayEquals(file.bytes, fresh.read().items.single().bytes)
        assertFalse(pending.exists())
    }

    @Test fun admissionIsBoundedAndReviewMatchesPublication() {
        val disk = VaultDisk(temp.root, { local }, VaultLease { 0L })
        val start = disk.append(disk.read(), listOf(note))
        val duplicates = List(47) { note.copy(title = note.title.uppercase()) }
        val planned = resolveCopies(start.items, duplicates)
        val full = disk.append(start, duplicates)
        assertEquals(planned.map { it.title }, full.items.drop(1).map { it.title })
        rejected { disk.append(full, listOf(file)) }
        assertEquals(48, disk.read().items.size)
        val large = file.copy(bytes = ByteArray(ITEM_LIMIT))
        rejected { resolveCopies(listOf(note), listOf(large, large)) }
    }

    @Test fun vaultIsPrivateAndHasNoIntentFilters() {
        val src = File("src/main").takeIf { it.isDirectory } ?: File("app/src/main")
        val manifest = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(File(src, "AndroidManifest.xml"))
        val nodes = manifest.getElementsByTagName("activity")
        val vault = (0 until nodes.length).map { nodes.item(it) as org.w3c.dom.Element }
            .single { it.getAttribute("android:name") == ".VaultActivity" }
        assertEquals("false", vault.getAttribute("android:exported"))
        assertEquals(0, vault.getElementsByTagName("intent-filter").length)
    }

    @Test fun providerTruncationAndCanceledReadsCannotBecomeCopies() {
        val stream = file.bytes.inputStream()
        rejected { readVaultFile(stream, file.bytes.size.toLong() + 1) {} }
        rejected { readVaultFile(file.bytes.inputStream(), null) { throw InterruptedException() } }
        assertArrayEquals(file.bytes, readVaultFile(file.bytes.inputStream(), null) {})
    }

    @Test fun rejectOversizeAndEmptyInput() {
        rejected { readVaultBytes(ByteArray(1_048_577).inputStream(), 1_048_576) }
        rejected { readVaultBytes(byteArrayOf().inputStream(), 1_048_576) }
        rejected { VaultBackup.export(emptyList(), password) }
    }
}
