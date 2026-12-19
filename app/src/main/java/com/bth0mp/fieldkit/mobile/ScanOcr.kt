package com.bth0mp.fieldkit.mobile

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import com.googlecode.tesseract.android.TessBaseAPI
import com.googlecode.tesseract.android.TessBaseAPI.PageIteratorLevel.*
import java.io.*
import java.net.URL
import kotlinx.coroutines.*

private const val ENGLISH_URL = "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/87416418657359cb625c412a48b6e1d6d41c29bd/eng.traineddata"
private const val ENGLISH_HASH = "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"
private const val ENGLISH_SIZE = 4_113_088L

internal fun File.validEnglish() = length() == ENGLISH_SIZE && scanDigest(this) == ENGLISH_HASH

internal fun installEnglish(input: InputStream, target: File, checkpoint: () -> Unit) {
    val part = File(target.parentFile, "english.part")
    try {
        part.outputStream().use { output ->
            val bytes = ByteArray(32768)
            var count = 0L
            while (true) {
                checkpoint()
                val n = input.read(bytes)
                if (n == -1) break
                count += n
                require(n > 0 && count <= ENGLISH_SIZE)
                output.write(bytes, 0, n)
            }
            output.fd.sync()
        }
        require(part.validEnglish())
        checkpoint()
        check(part.renameTo(target))
    } finally { part.delete() }
}

internal class ScanOcr(private val context: Context) {
    private val root = File(context.noBackupFilesDir, "ocr-v1")
    val english = File(root, "tessdata/eng.traineddata")
    fun problem(): String? {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return "Cannot check device memory."
        val info = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        return when {
            "arm64-v8a" !in Build.SUPPORTED_ABIS || !android.os.Process.is64Bit() -> "OCR needs a 64-bit ARM device."
            manager.isLowRamDevice || info.lowMemory || info.availMem < 256L * 1024 * 1024 -> "Not enough available memory for OCR."
            !english.validEnglish() && context.noBackupFilesDir.usableSpace < ENGLISH_SIZE * 2 -> "Free space for English setup first."
            else -> null
        }
    }

    suspend fun download(): Unit = coroutineScope {
        check(problem() == null)
        val folder = checkNotNull(english.parentFile)
        check(folder.isDirectory || folder.mkdirs())
        val connection = openFieldkitConnection(URL(ENGLISH_URL))
        // Cancelling closes the socket, so a server that stopped answering does not hold the cancel for ten seconds.
        val stopper = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { connection.disconnect() }
        }
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.setRequestProperty("Accept-Encoding", "identity")
            check(connection.responseCode == 200 && connection.contentLengthLong in listOf(-1L, ENGLISH_SIZE))
            connection.inputStream.use { installEnglish(it, english) { ensureActive() } }
        } catch (e: IOException) {
            // A cancelled download reports its closed socket as cancellation, not as a failed download.
            ensureActive()
            throw e
        } finally {
            stopper.cancel()
            connection.disconnect()
        }
    }

    suspend fun recognize(image: Bitmap): List<ScanLine> = coroutineScope {
        check(problem() == null && english.validEnglish())
        val api = TessBaseAPI()
        try {
            check(api.init(root.absolutePath, "eng", TessBaseAPI.OEM_LSTM_ONLY))
            api.pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO
            api.setImage(image)
            ensureActive()
            // Stop from another thread on cancellation. Never recycle under a native call.
            val stopper = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { if (!this@coroutineScope.isActive) api.stop() }
            }
            try {
                if (api.getUTF8Text().isNullOrBlank()) return@coroutineScope emptyList()
            } finally { withContext(NonCancellable) { stopper.cancelAndJoin() } }
            ensureActive()
            val iterator = api.resultIterator ?: return@coroutineScope emptyList()
            try {
                iterator.begin()
                val lines = mutableListOf<ScanLine>()
                var total = 0
                var words = 0
                var raw = ""
                var bounds: ScanBox? = null
                var confidence = 100
                do {
                    ensureActive()
                    require(++words <= PDF_TEXT)
                    if (iterator.isAtBeginningOf(RIL_TEXTLINE)) {
                        raw = iterator.getUTF8Text(RIL_TEXTLINE).orEmpty().trim()
                        val rect = iterator.getBoundingRect(RIL_TEXTLINE)
                        bounds = rect?.let { ScanBox(it.left, it.top, it.right, it.bottom) }
                        confidence = 100
                    }
                    confidence = minOf(confidence, iterator.confidence(RIL_WORD).toInt().coerceIn(0, 100))
                    if (iterator.isAtFinalElement(RIL_TEXTLINE, RIL_WORD) && raw.isNotBlank()) {
                        total += raw.length + if (lines.isEmpty()) 0 else 1
                        require(total <= PDF_TEXT && lines.size < SCAN_LINES)
                        lines.add(ScanLine(requireNotNull(bounds), raw, confidence))
                    }
                } while (iterator.next(RIL_WORD))
                lines
            } finally { iterator.delete() }
        } finally { api.recycle() }
    }
}
