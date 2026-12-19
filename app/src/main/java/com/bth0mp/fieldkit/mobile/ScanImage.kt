package com.bth0mp.fieldkit.mobile

import android.content.Context
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import androidx.core.graphics.createBitmap
import java.io.*
import kotlinx.coroutines.*

internal class ScanDraft(val page: ScanPage, val bitmap: Bitmap, val png: ByteArray) {
    fun edit(next: ScanPage) = ScanDraft(next, bitmap, png)
}

internal fun Bitmap.scanDraft(page: ScanPage): ScanDraft {
    require(width == page.width && height == page.height)
    val output = ByteArrayOutputStream()
    check(compress(Bitmap.CompressFormat.PNG, 100, output))
    return ScanDraft(page, this, output.toByteArray())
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

internal suspend fun Context.scanPhoto(uri: Uri): ScanDraft {
    require(uri.scheme == "content")
    val dir = File(cacheDir, "scan-input")
    check(dir.isDirectory || dir.mkdirs())
    val copy = File(dir, "incoming")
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
        opts.inSampleSize = scanSample(opts.outWidth, opts.outHeight)
        opts.inJustDecodeBounds = false
        val exif = try { ExifInterface(copy.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        catch (_: IOException) { 1 } // Some platform versions cannot read WebP/PNG metadata.
        val (angle, mirror) = scanOrientation(exif)
        currentCoroutineContext().ensureActive()
        val src = requireNotNull(BitmapFactory.decodeFile(copy.path, opts))
        require(maxOf(src.width, src.height) <= SCAN_EDGE)
        val swap = angle == 90 || angle == -90
        val image = createBitmap(if (swap) src.height else src.width, if (swap) src.width else src.height)
        Canvas(image).apply {
            drawColor(Color.WHITE)
            translate(image.width / 2f, image.height / 2f)
            if (mirror) scale(-1f, 1f)
            rotate(angle.toFloat())
            drawBitmap(src, -src.width / 2f, -src.height / 2f, null)
        }
        src.recycle()
        currentCoroutineContext().ensureActive()
        return image.scanDraft(ScanPage("Manual", image.width, image.height, "Photo", emptyList()))
    } finally { copy.delete() }
}

internal suspend fun Context.scanPdf(book: PdfBook, number: Int, linked: Boolean): ScanDraft {
    val job = currentCoroutineContext().job
    val digest = scanDigest(book.file) { job.ensureActive() }
    val result = requestPdf(this, book, number)
    check(scanDigest(book.file) { job.ensureActive() } == digest)
    val image = checkNotNull(result.image)
    val pdf = ScanPdf(if (linked) book.file.name else "", number, digest)
    val lines = result.blocks.ifEmpty {
        if (result.text.isBlank()) emptyList() else listOf(ScanLine(ScanBox(0, 0, image.width, image.height), result.text, 100))
    }
    return image.scanDraft(ScanPage(book.title, image.width, image.height, if (lines.isEmpty()) "PDF" else "PDF text", lines, pdf))
}
