package com.bth0mp.fieldkit.mobile

import android.graphics.Bitmap
import java.io.File
import java.io.OutputStream
import kotlin.random.Random

internal object Picture {
    private external fun draw(path: String, text: String, seed: Int): IntArray?

    @Synchronized fun generate(weights: File, prompt: String): Bitmap {
        require(weights.length() == pictureModel.size && prompt.length in 1..HomeMode.Image.limit)
        System.loadLibrary("picture")
        val pixels = checkNotNull(draw(weights.path, prompt, Random.nextInt(Int.MAX_VALUE)))
        check(pixels.any { it != pixels.first() })
        return Bitmap.createBitmap(pixels, 384, 384, Bitmap.Config.ARGB_8888)
    }
}

fun Bitmap.writePng(output: OutputStream) {
    if (!compress(Bitmap.CompressFormat.PNG, 100, output)) throw java.io.IOException("PNG encoding failed")
}
