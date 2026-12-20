package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import java.io.*
import java.util.UUID
import kotlinx.coroutines.*

// `shown` is the part of the oriented photo that this draft displays. It is set only with a photo copy.
internal class ScanDraft(val page: ScanPage, val bitmap: Bitmap, val png: ByteArray, val source: ScanSource? = null,
                         val shown: ScanBox? = null) {
    fun edit(next: ScanPage) = ScanDraft(next, bitmap, png, source, shown)
}

// The photo copy, kept while the draft uses it. A crop keeps it so the next crop reads the original again.
internal class ScanSource(val file: File, val rawWidth: Int, val rawHeight: Int, val exif: Int)

internal fun Context.scanSourceFolder() = File(cacheDir, "scan-source")

// What a camera capture, a picked PDF or a page transfer leaves in the cache when the process ends before its step
// does. A capture is a full-size photo and can hold location data.
internal fun scanLeftovers(cache: File): List<File> = listOf("scan-camera", "scan-pdf", "scan-input").map { File(cache, it) }
internal fun cleanScanLeftovers(cache: File) { scanLeftovers(cache).forEach { it.deleteRecursively() } }

internal fun scanSourceGarbage(listing: List<File>, keep: File?): List<File> = listing.filter { it != keep }

// Removes every copy in the folder except the one the current draft still uses.
internal fun cleanScanSources(folder: File, keep: File?) {
    scanSourceGarbage(folder.listFiles()?.toList().orEmpty(), keep).forEach { it.delete() }
}

internal fun Bitmap.scanDraft(page: ScanPage, source: ScanSource? = null, shown: ScanBox? = null): ScanDraft {
    require(width == page.width && height == page.height)
    val output = ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.PNG, 100, output))
    return ScanDraft(page, this, output.toByteArray(), source, shown)
}

internal fun ScanEntry.loadImage(): ScanDraft {
    val bytes = image()
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    require(opts.outWidth == page.width && opts.outHeight == page.height)
    return ScanDraft(page, checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)), bytes)
}

internal fun ScanDraft.transform(box: ScanBox, rotate: Boolean, degrees: Float): ScanDraft {
    box.checkSize(page.width, page.height)
    if (!rotate && degrees == 0f) source?.let { cropOriginal(box, it) }?.let { return it }
    val next = if (degrees == 0f) {
        Bitmap.createBitmap(bitmap, box.left, box.top, box.right - box.left, box.bottom - box.top,
            Matrix().apply { if (rotate) setRotate(90f) }, false)
    } else {
        val fit = straightenScale(page.width, page.height, degrees)
        createBitmap(page.width, page.height).also { target ->
            Canvas(target).apply {
                drawColor(Color.WHITE)
                translate(page.width / 2f, page.height / 2f)
                rotate(degrees)
                scale(fit, fit)
                drawBitmap(bitmap, -page.width / 2f, -page.height / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
    }
    return next.scanDraft(page.copy(width = next.width, height = next.height, kind = "Photo", lines = emptyList()))
}

// Decodes only the cropped part of the kept photo, at up to the scan edge. Null when the copy cannot be read,
// and the caller then crops the draft bitmap.
private fun ScanDraft.cropOriginal(box: ScanBox, original: ScanSource): ScanDraft? {
    val at = shown ?: return null
    val whole = scanOriented(original.rawWidth, original.rawHeight, original.exif)
    val area = scanWindow(at, page.width, page.height, box)
    val region = scanRegion(area, whole.right, whole.bottom, original.rawWidth, original.rawHeight, original.exif)
    val part = try { decodeRegion(original, region) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    if (part == null) return null
    val (width, height) = scanFit(part.width, part.height)
    val fitted = part.fit(width, height)
    val oriented = fitted.orient(original.exif)
    fitted.recycle()
    return oriented.scanDraft(page.copy(width = oriented.width, height = oriented.height, kind = "Photo", lines = emptyList()), original, area)
}

private fun decodeRegion(original: ScanSource, region: ScanBox): Bitmap? {
    val decoder = BitmapRegionDecoder.newInstance(original.file.path, false) ?: return null
    return try {
        val options = BitmapFactory.Options().apply {
            inSampleSize = scanSample(region.right - region.left, region.bottom - region.top)
        }
        decoder.decodeRegion(Rect(region.left, region.top, region.right, region.bottom), options)
    } finally { decoder.recycle() }
}

private fun Bitmap.fit(width: Int, height: Int): Bitmap {
    if (this.width == width && this.height == height) return this
    val scaled = scale(width, height, filter = true)
    recycle()
    return scaled
}

// The EXIF orientation applied to pixels, for a whole photo or for a cropped part.
private fun Bitmap.orient(exif: Int): Bitmap {
    val (angle, mirror) = scanOrientation(exif)
    val swap = angle == 90 || angle == -90
    val source = this
    val target = createBitmap(if (swap) height else width, if (swap) width else height)
    Canvas(target).apply {
        drawColor(Color.WHITE)
        translate(target.width / 2f, target.height / 2f)
        if (mirror) scale(-1f, 1f)
        rotate(angle.toFloat())
        drawBitmap(source, -source.width / 2f, -source.height / 2f, null)
    }
    return target
}

internal suspend fun Context.scanPhoto(uri: Uri): ScanDraft {
    require(uri.scheme == "content")
    val dir = scanSourceFolder()
    check(dir.isDirectory || dir.mkdirs())
    val copy = File(dir, "${UUID.randomUUID()}.img")
    try {
        checkNotNull(contentResolver.openInputStream(uri)).use { input ->
            copy.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(n > 0 && total <= PDF_BYTES)
                    output.write(buffer, 0, n)
                }
            }
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(copy.path, opts)
        require(opts.outMimeType in listOf("image/jpeg", "image/png", "image/webp"))
        val rawWidth = opts.outWidth
        val rawHeight = opts.outHeight
        if (scanTooLarge(rawWidth, rawHeight)) throw ScanRefusal("This photo is too large in pixels.")
        opts.inSampleSize = scanSample(rawWidth, rawHeight)
        opts.inJustDecodeBounds = false
        val exif = try { ExifInterface(copy.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        catch (_: IOException) { 1 } // Some platform versions cannot read WebP/PNG metadata.
        currentCoroutineContext().ensureActive()
        val decoded = requireNotNull(BitmapFactory.decodeFile(copy.path, opts))
        val (width, height) = scanFit(decoded.width, decoded.height)
        val fitted = decoded.fit(width, height)
        val image = fitted.orient(exif)
        fitted.recycle()
        currentCoroutineContext().ensureActive()
        return image.scanDraft(photoPage(image.width, image.height), ScanSource(copy, rawWidth, rawHeight, exif),
            scanOriented(rawWidth, rawHeight, exif))
    } catch (e: Throwable) {
        copy.delete()
        throw e
    }
}

internal suspend fun Context.scanPdf(book: PdfBook, number: Int, linked: Boolean): ScanDraft {
    val job = currentCoroutineContext().job
    val digest = scanDigest(book.file) { job.ensureActive() }
    val result = requestPdf(this, book, number, edge = SCAN_EDGE)
    check(scanDigest(book.file) { job.ensureActive() } == digest)
    val image = checkNotNull(result.image)
    val pdf = ScanPdf(if (linked) book.file.name else "", number, digest)
    val lines = result.blocks.ifEmpty {
        if (result.text.isBlank()) emptyList() else listOf(ScanLine(ScanBox(0, 0, image.width, image.height), result.text, 100))
    }
    return image.scanDraft(ScanPage(book.title, image.width, image.height, if (lines.isEmpty()) "PDF" else "PDF text", lines, pdf))
}
