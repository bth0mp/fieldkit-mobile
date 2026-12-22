package com.bth0mp.fieldkit.mobile

import android.app.Service
import android.content.*
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.*
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.core.graphics.createBitmap
import java.io.*
import java.nio.ByteBuffer
import kotlinx.coroutines.*

// Only the isolated process parses PDF bytes. It receives a read-only file and a
// write-only pipe, never a provider URI, library path or permission to open files.
class PdfPageService : Service() {
    private val worker = HandlerThread("page")
    private lateinit var endpoint: Messenger

    override fun onCreate() {
        super.onCreate()
        worker.start()
        endpoint = Messenger(Handler(worker.looper) { message ->
            // The caller treats a short pipe as a failed request. Never log document data.
            pdfReply {
                val data = message.data
                @Suppress("DEPRECATION")
                val pipe = checkNotNull(data.getParcelable<ParcelFileDescriptor>("pipe"))
                DataOutputStream(ParcelFileDescriptor.AutoCloseOutputStream(pipe).buffered()).use { out ->
                    @Suppress("DEPRECATION")
                    checkNotNull(data.getParcelable<ParcelFileDescriptor>("input")).use { input ->
                        PdfRenderer(input).use {
                            if (data.getBoolean("text")) sendText(it, message.arg1, out)
                            else send(it, message.arg1, data.getString("find"), data.getInt("edge", PDF_EDGE), out)
                        }
                    }
                }
            }
            true
        })
    }

    override fun onBind(intent: Intent): IBinder = endpoint.binder
    override fun onDestroy() {
        worker.quitSafely()
        super.onDestroy()
    }

    // The text of one group of pages, without drawing them. It has to equal what send gives for the same page:
    // a citation made from it is checked against that. A page whose text cannot be read counts as blank there too.
    private fun sendText(pdf: PdfRenderer, number: Int, out: DataOutputStream) {
        if (Build.VERSION.SDK_INT < 35) error("No text API")
        val range = pdfRange(number, pdf.pageCount)
        out.writeInt(pdf.pageCount)
        out.writeInt(range.count())
        for (p in range) pdf.openPage(p - 1).use { page ->
            out.writeInt(page.width)
            out.writeInt(page.height)
            val text = try { pdfText(page.textContents.asSequence().map { it.text }) } catch (_: Exception) { null }
            out.writeUTF(text.orEmpty())
            out.writeBoolean(text == null)
        }
    }

    private fun send(pdf: PdfRenderer, number: Int, query: String?, edge: Int, out: DataOutputStream) {
        val count = pdf.pageCount
        require(number in 1..count && edge in 1..SCAN_EDGE)
        out.writeInt(count)
        if (query != null) {
            if (Build.VERSION.SDK_INT < 35) error("No text API")
            val hits = pdfSearch(number, count, query) { p ->
                pdf.openPage(p - 1).use { page -> pdfText(page.textContents.asSequence().map { it.text }) }
            }
            out.writeInt(hits.size)
            hits.forEach { out.writeInt(it.page); out.writeUTF(it.excerpt) }
            return
        }
        pdf.openPage(number - 1).use { page ->
            val (w, h) = pdfDimensions(page.width, page.height, edge)
            val bitmap = createBitmap(w, h)
            try {
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val pixels = ByteBuffer.allocate(w * h * 4)
                bitmap.copyPixelsToBuffer(pixels)
                out.writeInt(page.width)
                out.writeInt(page.height)
                out.writeInt(w)
                out.writeInt(h)
                out.write(pixels.array())
            } finally { bitmap.recycle() }
            val parts = if (Build.VERSION.SDK_INT >= 35) try {
                page.textContents
            } catch (_: Exception) { emptyList() } else emptyList()
            val text = if (Build.VERSION.SDK_INT >= 35) try {
                pdfText(parts.asSequence().map { it.text })
            } catch (_: Exception) { "" } else ""
            out.writeUTF(text)
            // Coordinates travel with the corresponding PDF block, never through Binder.
            val blocks = if (Build.VERSION.SDK_INT >= 35) runCatching {
                require(parts.size <= SCAN_LINES)
                var total = 0
                parts.mapNotNull { part ->
                    val text = part.text.trim()
                    if (text.isEmpty()) return@mapNotNull null
                    total += text.length + 1
                    require(total <= PDF_TEXT)
                    val rect = android.graphics.RectF()
                    part.bounds.forEach { rect.union(it) }
                    fun x(v: Float) = (v * w / page.width).toInt().coerceIn(0, w)
                    fun y(v: Float) = (v * h / page.height).toInt().coerceIn(0, h)
                    val box = ScanBox(x(rect.left), y(rect.top), x(rect.right), y(rect.bottom))
                    box.checkSize(w, h)
                    ScanLine(box, text, 100)
                }
            }.getOrNull().orEmpty() else emptyList()
            out.writeInt(blocks.size)
            for (block in blocks) {
                with(block.box) { out.writeInt(left); out.writeInt(top); out.writeInt(right); out.writeInt(bottom) }
                out.writeUTF(block.raw)
            }
        }
    }
}

// A failed answer ends early, so the pipe closes short and the caller shows the page as unavailable.
// An out-of-memory error is answered the same way, so the :pdf process stays alive.
internal fun pdfReply(answer: () -> Unit) {
    try { answer() } catch (_: Exception) { } catch (_: OutOfMemoryError) { }
}

internal data class PdfResult(val count: Int, val image: Bitmap? = null, val text: String = "",
                              val hits: List<PdfHit> = emptyList(), val renderHash: String = "",
                              val blocks: List<ScanLine> = emptyList(), val pageWidth: Int = 0, val pageHeight: Int = 0)

// Largest page side, in PDF points, that the isolated process may report.
private const val PDF_POINTS = 20_000

// Poll before each read so a stalled renderer cannot keep a canceled reader waiting.
private class PagePipe(fd: ParcelFileDescriptor, private val job: Job) : ParcelFileDescriptor.AutoCloseInputStream(fd) {
    private val poll = arrayOf(StructPollfd().apply {
        this.fd = fd.fileDescriptor
        events = OsConstants.POLLIN.toShort()
    })
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        do { job.ensureActive() } while (Os.poll(poll, 100) == 0)
        return super.read(buffer, offset, length)
    }
}

// Binds the isolated process, hands it the file and a pipe, and reads one answer.
private suspend fun <T> askPdf(context: Context, book: PdfBook, number: Int, extra: Bundle.() -> Unit, read: (DataInputStream) -> T): T =
    withContext(Dispatchers.IO) {
        withTimeout(20000) {
            val bound = CompletableDeferred<IBinder>()
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) { bound.complete(service) }
                override fun onServiceDisconnected(name: ComponentName) { bound.completeExceptionally(IOException()) }
            }
            try {
                check(context.bindService(Intent(context, PdfPageService::class.java), connection, Context.BIND_AUTO_CREATE))
                val remote = Messenger(bound.await())
                val (input, output) = ParcelFileDescriptor.createPipe()
                input.use {
                    output.use {
                        ParcelFileDescriptor.open(book.file, ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
                            remote.send(Message.obtain().apply {
                                arg1 = number
                                data = Bundle().apply {
                                    putParcelable("input", file)
                                    putParcelable("pipe", output)
                                    extra()
                                }
                            })
                        }
                    }
                    DataInputStream(PagePipe(input, coroutineContext.job).buffered()).use(read)
                }
            } finally { context.unbindService(connection) }
        }
    }

internal suspend fun requestPdfText(context: Context, book: PdfBook, number: Int): PdfTextBatch =
    askPdf(context, book, number, { putBoolean("text", true) }) { input ->
        val count = input.readInt()
        PdfTextBatch(count, input.pdfTexts(pdfRange(number, count)))
    }

internal suspend fun requestPdf(context: Context, book: PdfBook, number: Int, query: String? = null, edge: Int = PDF_EDGE): PdfResult =
    askPdf(context, book, number, { putString("find", query); putInt("edge", edge) }) { input ->
        val count = input.readInt()
        val range = pdfRange(number, count)
        if (query != null) PdfResult(count, hits = input.pdfHits(range))
        else {
            val pageWidth = input.readInt().also { require(it in 1..PDF_POINTS) }
            val pageHeight = input.readInt().also { require(it in 1..PDF_POINTS) }
            val (w, h, pixels) = input.pdfPixels()
            val text = input.readUTF().also { require(it.length <= PDF_TEXT) }
            val image = createBitmap(w, h)
            image.copyPixelsFromBuffer(ByteBuffer.wrap(pixels))
            val hash = if (text.isBlank()) "" else {
                val digest = java.security.MessageDigest.getInstance("SHA-256").digest(pixels)
                "$w:$h:${java.math.BigInteger(1, digest).toString(16)}"
            }
            val blocks = input.scanBlocks(w, h)
            PdfResult(count, image, text, renderHash = hash, blocks = blocks, pageWidth = pageWidth, pageHeight = pageHeight)
        }
    }
