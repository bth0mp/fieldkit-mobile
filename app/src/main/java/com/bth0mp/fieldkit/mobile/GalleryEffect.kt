package com.bth0mp.fieldkit.mobile

import java.security.MessageDigest

internal class GallerySource(val entry: Gallery.Entry, bytes: ByteArray) {
    private val fingerprint = digest(bytes)
    private fun digest(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
    fun matches(bytes: ByteArray) = fingerprint.contentEquals(digest(bytes))
}

internal enum class GalleryEffect(val label: String) {
    Silver("Silver"), Amber("Amber print"), VioletInk("Violet ink"), Poster("Block color");

    fun applyTo(pixels: IntArray): IntArray {
        require(pixels.size == 384 * 384)
        return IntArray(pixels.size) { index ->
            val pixel = pixels[index]
            val red = (pixel ushr 16) and 255
            val green = (pixel ushr 8) and 255
            val blue = pixel and 255
            val light = (77 * red + 150 * green + 29 * blue + 128) ushr 8
            val color = when (this) {
                Silver -> rgb(light, light, light)
                Amber -> rgb((light * 6 / 5).coerceAtMost(255), light, light * 7 / 10)
                VioletInk -> rgb(26 + light * 9 / 10, 12 + light * 9 / 10, 55 + light * 3 / 4)
                Poster -> rgb(red / 64 * 85, green / 64 * 85, blue / 64 * 85)
            }
            (pixel and 0xff000000.toInt()) or color
        }
    }

    private fun rgb(r: Int, g: Int, b: Int) = (r shl 16) or (g shl 8) or b
}
