package com.bth0mp.fieldkit.mobile

import java.io.File
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScanPageTest {
    @get:Rule val temp = TemporaryFolder()
    private val first = ScanBox(2, 1, 98, 22)
    private val second = ScanBox(2, 32, 98, 52)
    private val lines = listOf(ScanLine(first, "Close the valve", 94), ScanLine(second, "at 8O psi", 41))
    private fun page() = ScanPage("Manual", 100, 120, "OCR", lines)
    private val image = "synthetic pixels".toByteArray()

    @Test fun straightenFitsTheWholePageWithinTheSameBound() {
        val scale = straightenScale(1200, 1800, 8f)
        assertTrue(scale in 0.8f..0.95f)
        assertEquals(scale, straightenScale(1800, 1200, -8f), .001f)
        assertEquals(1f, straightenScale(1000, 500, 0f), 0f)
        assertThrows(IllegalArgumentException::class.java) { straightenScale(10, 20, Float.NaN) }
    }

    @Test fun stalePdfKeepsOnlyThePinnedSnapshotAndRejectsRecordTampering() {
        val pdf = temp.newFile("fixture.pdf").apply { writeText("%PDF-old") }
        val store = ScanStore(temp.root, temp.root)
        val page = page().copy(kind = "PDF text", lines = listOf(lines.first()), pdf = ScanPdf(pdf.name, 3, scanDigest(pdf)))
        val saved = store.save(page, image)
        val key = saved.document.links.single().key
        assertFalse(saved.stale)
        pdf.writeText("%PDF-new")
        val old = store.find(key)!!
        assertTrue(old.stale)
        assertArrayEquals(image, old.image())
        assertEquals(3, old.page.pdf!!.number)
        File(saved.dir, "record").appendText("tampered")
        assertThrows(IllegalArgumentException::class.java) { store.find(key) }
        var warning = false
        assertTrue(store.entries { warning = true }.isEmpty())
        assertTrue(warning)
    }

    @Test fun photoSampleKeepsTheLongSideAtOrAboveTwoThousandPixels() {
        assertEquals(2, scanSample(4000, 3000))
        assertEquals(2, scanSample(4032, 3024))
        assertEquals(4, scanSample(8160, 6120))
        assertEquals(4, scanSample(12000, 9000))
        assertEquals(8, scanSample(16320, 12240))
        assertEquals(16, scanSample(32000, 4000))
        assertEquals(1, scanSample(1999, 1500))
        assertEquals(1, scanSample(1280, 800))
        assertEquals(1280 to 800, scanFit(1280, 800))
        assertEquals(2048 to 1536, scanFit(4000, 3000))
    }

    @Test fun decodedPhotoDraftIsAtMostTheScanEdge() {
        for ((width, height) in listOf(4000 to 3000, 4032 to 3024, 8160 to 6120, 12000 to 9000, 16320 to 12240, 32000 to 4000)) {
            val sample = scanSample(width, height)
            val (fitWidth, fitHeight) = scanFit(width / sample, height / sample)
            assertTrue("$width x $height", maxOf(fitWidth, fitHeight) in 2000..SCAN_EDGE)
            assertTrue(fitWidth in 1..SCAN_EDGE && fitHeight in 1..SCAN_EDGE)
        }
    }

    @Test fun onlyTheSideLimitRefusesAPhotoNotThePixelCount() {
        assertFalse(scanTooLarge(16320, 12240))
        assertFalse(scanTooLarge(32000, 32000))
        assertTrue(scanTooLarge(32001, 100))
        assertTrue(scanTooLarge(100, 32001))
    }

    @Test fun cropBoxMapsBackToTheOriginalPhotoWithItsOrientation() {
        assertEquals(ScanBox(0, 0, 1536, 2048), scanRegion(ScanBox(0, 0, 768, 1024), 1536, 2048, 3072, 4096, 1))
        assertEquals(ScanBox(0, 1500, 2000, 3000), scanRegion(ScanBox(0, 0, 768, 1024), 1536, 2048, 4000, 3000, 6))
        assertEquals(ScanBox(2000, 0, 4000, 3000), scanRegion(ScanBox(0, 0, 1024, 1536), 2048, 1536, 4000, 3000, 2))
        assertThrows(IllegalArgumentException::class.java) { scanRegion(ScanBox(0, 0, 1537, 10), 1536, 2048, 4000, 3000, 1) }
    }

    @Test fun sampleBeforeDecodeAndHandleMirroredSideways() {
        assertEquals(4, scanSample(12000, 8000))
        assertEquals(1, scanSample(1280, 800))
        assertThrows(IllegalArgumentException::class.java) { scanSample(Int.MAX_VALUE, 100) }
        assertEquals(90 to false, scanOrientation(6))
        assertEquals(-90 to true, scanOrientation(7))
        assertThrows(IllegalArgumentException::class.java) { first.checkSize(50, 100) }
    }

    @Test fun noIndexUntilApprovalAndCancellationLeavesNothing() {
        val store = ScanStore(temp.root)
        assertFalse(page().ready)
        assertTrue(lines[1].copy(confidence = 100).needsCheck)
        assertTrue(lines[0].copy(confidence = 20).needsCheck)
        assertThrows(IllegalArgumentException::class.java) { store.save(page(), image) }
        val unclear = page().copy(lines = listOf(lines[1].copy(unclear = true)))
        assertFalse(unclear.body.contains("8O"))
        assertTrue(unclear.body.contains("unclear"))
        assertThrows(CancellationException::class.java) { store.save(unclear, image) { throw CancellationException() } }
        assertTrue(store.entries().isEmpty())
    }

    @Test fun editedNumberRoundTripsAndSearchOpensOnlyItsRegion() {
        val store = ScanStore(temp.root)
        val corrected = page().copy(lines = listOf(lines.first(), lines.last().copy(edit = "at 80 psi", checked = true)))
        store.save(corrected, image)
        val entry = ScanStore(temp.root).entries().single()
        assertEquals("at 8O psi", entry.page.lines.last().raw)
        assertEquals("at 80 psi", entry.page.lines.last().edit)
        val sources = listOf(ShelfSource("guide", text = { "maximum 80 psi" }), entry.source)
        assertEquals(2, searchShelf(sources, "80 psi").hits.size)
        assertTrue(searchShelf(sources, "8O psi").hits.isEmpty())
        val quote = entry.document.slice("pressure", corrected.body.indexOf("80"), corrected.body.length)
        val citation = Citation(decodeLinks(quote.links.encodeLinks()).single(), quote.body)
        assertEquals(listOf(second), entry.regions(citation))
        assertTrue(entry.regions(Citation(citation.link, "90 psi")).isEmpty())
        assertArrayEquals(image, entry.image())
        entry.picture.writeText("replacement")
        assertThrows(IllegalArgumentException::class.java) { entry.image() }
        store.remove(entry)
        assertTrue(store.entries().isEmpty())
    }

    @Test fun sameNameAndLengthIsNotSameEdition() {
        val pdf = temp.newFile("manual.pdf").apply { writeText("%PDF-A") }
        val edition = ScanPdf(pdf.name, 2, scanDigest(pdf))
        assertTrue(edition.current(temp.root))
        pdf.writeText("%PDF-B")
        assertFalse(edition.current(temp.root))
        pdf.delete()
        assertFalse(edition.current(temp.root))
    }

    @Test fun twoPhotosCanBeToldApartWithoutSavingTheirOriginalNames() {
        val a = photoPage(100, 120)
        val b = photoPage(100, 120)
        assertNotEquals(a.title, b.title)
        assertTrue(Regex("Scan [0-9a-f]{12}").matches(a.title))
        val store = ScanStore(temp.root)
        val reviewed = a.copy(lines = lines.map { it.copy(checked = true) }, kind = "OCR")
        store.keep(reviewed, image)
        assertEquals(a.title, ScanStore(temp.root).restore()!!.page.title)
        val edited = reviewed.copy(title = "Radio")
        assertEquals("Radio", store.save(edited, image).page.title)
    }

    @Test fun draftIsSeparateAndEditingInvalidatesPreviousCheck() {
        val store = ScanStore(temp.root)
        val reviewed = lines.last().copy(checked = true)
        val changed = reviewed.revise("at 90 psi")
        assertTrue(changed.pending)
        assertEquals(reviewed.raw, changed.raw)
        val next = page().copy(lines = listOf(changed))
        store.keep(page(), image)
        store.keep(next, image)
        val reload = ScanStore(temp.root)
        assertEquals(next, reload.restore()!!.page)
        assertTrue(reload.entries().isEmpty())
        reload.discard()
        assertNull(store.restore())
    }

    @Test fun phraseAcrossLinesPinsBothBoxesAfterRestartAndCannotRebind() {
        val store = ScanStore(temp.root)
        val revised = page().copy(lines = lines.map { it.copy(checked = true) })
        val entry = store.save(revised, image)
        val range = revised.matches("VALVE at").single()
        val passage = entry.document.slice("test", range.first, range.last + 1)
        val turn = Turn("where", "answer", "model", passage.title, passage.body, links = decodeLinks(passage.links.encodeLinks()))
        val citation = turn.citations().single()
        val restarted = ScanStore(temp.root)
        assertEquals(listOf(first, second), restarted.find(citation.link.key)!!.regions(citation))
        assertEquals(listOf(second), entry.regions(Citation(entry.document.links.single().copy(start = 16, length = 9), "at 8O psi")))
        store.remove(entry)
        store.save(revised, image)
        assertNull(restarted.find(citation.link.key))
    }

    @Test fun aMatchBringsTheTextAroundItAndOpensAsACitation() {
        val entry = ScanStore(temp.root).save(page().copy(lines = lines.map { it.copy(checked = true) }), image)
        val passage = entry.passage("valve", 0)
        assertTrue(passage.body.contains("at 8O psi"))
        assertEquals(listOf(first, second), entry.regions(Citation(passage.links.single(), passage.body)))
        assertEquals(entry.document.body, entry.passage("", 0).body)
    }

    @Test fun savedScanAnswersCanBeReusedUntilTheScanIsRemoved() {
        val store = ScanStore(temp.root)
        val entry = store.save(page().copy(lines = lines.map { it.copy(checked = true) }), image)
        val turn = entry.passage("valve", 0).snapshot("Which valve?", "")
        fun reuse() = kotlinx.coroutines.runBlocking {
            turn.verifyReuse("", null, store.cited(turn.links)) { error("not PDF") }
        }
        assertEquals(turn.excerpt, reuse()!!.body)
        store.remove(entry)
        assertNull(reuse())
    }

    @Test fun invalidBlockPipeAndOverlongTextFailClosed() {
        fun block(count: Int, right: Int, text: String): List<ScanLine> {
            val bytes = java.io.ByteArrayOutputStream()
            java.io.DataOutputStream(bytes).use {
                it.writeInt(count); it.writeInt(0); it.writeInt(0); it.writeInt(right); it.writeInt(10); it.writeUTF(text)
            }
            return java.io.DataInputStream(bytes.toByteArray().inputStream()).scanBlocks(40, 20)
        }
        assertEquals("text", block(1, 40, "text").single().raw)
        assertThrows(IllegalArgumentException::class.java) { block(1, 41, "text") }
        assertThrows(IllegalArgumentException::class.java) { block(SCAN_LINES + 1, 10, "text") }
        assertThrows(IllegalArgumentException::class.java) { block(1, 40, "x".repeat(PDF_TEXT + 1)) }
    }

    @Test fun canceledSetupPreservesPreviousFileAndRemovesPartial() {
        val pack = temp.newFile("eng.traineddata").apply { writeText("old") }
        var calls = 0
        assertThrows(CancellationException::class.java) {
            installEnglish(ByteArray(65536).inputStream(), pack) { if (++calls == 2) throw CancellationException() }
        }
        assertEquals("old", pack.readText())
        assertEquals(listOf(pack), temp.root.listFiles()!!.toList())
    }

    @Test fun everyExifOrientationValueMapsToItsRotationAndMirror() {
        val expected = listOf(0 to false, 0 to true, 180 to false, 180 to true, 90 to true, 90 to false, -90 to true, -90 to false)
        for ((index, pair) in expected.withIndex()) assertEquals("exif ${index + 1}", pair, scanOrientation(index + 1))
    }

    @Test fun cropOfACropKeepsItsPlaceInTheWholePhoto() {
        assertEquals(ScanBox(0, 0, 4000, 3000), scanOriented(4000, 3000, 1))
        assertEquals(ScanBox(0, 0, 3000, 4000), scanOriented(4000, 3000, 6))
        val first = scanWindow(scanOriented(4000, 3000, 1), 2000, 1500, ScanBox(100, 200, 700, 1000))
        assertEquals(ScanBox(200, 400, 1400, 2000), first)
        assertEquals(ScanBox(200, 400, 800, 1200), scanWindow(first, 600, 800, ScanBox(0, 0, 300, 400)))
    }

    @Test fun cropOfACropReadsTheSameOriginalAreaWithEachOrientation() {
        fun chain(exif: Int): ScanBox {
            val whole = scanOriented(4000, 3000, exif)
            val first = scanWindow(whole, whole.right / 2, whole.bottom / 2, ScanBox(100, 200, 700, 1000))
            return scanWindow(first, 600, 800, ScanBox(0, 0, 300, 400))
        }
        assertEquals(ScanBox(200, 400, 800, 1200), scanRegion(chain(1), 4000, 3000, 4000, 3000, 1))
        assertEquals(ScanBox(400, 2200, 1200, 2800), scanRegion(chain(6), 3000, 4000, 4000, 3000, 6))
        assertEquals(ScanBox(3200, 400, 3800, 1200), scanRegion(chain(2), 4000, 3000, 4000, 3000, 2))
        assertEquals(ScanBox(2800, 200, 3600, 800), scanRegion(chain(8), 3000, 4000, 4000, 3000, 8))
    }

    @Test fun reducedDraftIsReportedOnlyWhenACropLostTheOriginal() {
        assertTrue(scanCropFellBack(hadSource = true, keptSource = false, rotate = false, degrees = 0f))
        assertFalse(scanCropFellBack(hadSource = true, keptSource = true, rotate = false, degrees = 0f))
        assertFalse(scanCropFellBack(hadSource = true, keptSource = false, rotate = true, degrees = 0f))
        assertFalse(scanCropFellBack(hadSource = true, keptSource = false, rotate = false, degrees = 3f))
        assertFalse(scanCropFellBack(hadSource = false, keptSource = false, rotate = false, degrees = 0f))
    }

    @Test fun truncatedOversizedAndWrongLanguagePackAreRejected() {
        val pack = File(temp.root, "eng.traineddata")
        for (size in listOf(0, 4113087, 4113088, 4113089)) {
            assertThrows(IllegalArgumentException::class.java) { installEnglish(ByteArray(size).inputStream(), pack) {} }
            assertFalse(pack.exists())
        }
    }
}
