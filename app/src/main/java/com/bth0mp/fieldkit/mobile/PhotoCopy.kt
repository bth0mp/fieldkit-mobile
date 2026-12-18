package com.bth0mp.fieldkit.mobile

import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class PhotoSquare(val x: Int, val y: Int, val side: Int)

internal enum class PhotoAnchor {
    Start, Center, End;

    fun square(width: Int, height: Int): PhotoSquare {
        require(width in 1..512 && height in 1..512)
        val side = minOf(width, height)
        fun offset(space: Int) = when (this) {
            Start -> 0
            Center -> space / 2
            End -> space
        }
        return PhotoSquare(offset(width - side), offset(height - side), side)
    }
}

internal suspend fun readPhoto(stream: InputStream, data: ByteArray): Int = stream.use { input ->
    var n = 0
    while (n < data.size) {
        currentCoroutineContext().ensureActive()
        val count = input.read(data, n, minOf(65536, data.size - n))
        if (count < 0) break
        require(count > 0)
        n += count
    }
    currentCoroutineContext().ensureActive()
    require(n > 0 && (n < data.size || input.read() == -1))
    n
}
