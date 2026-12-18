package com.bth0mp.fieldkit.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

@Composable
fun Campfire(paused: Boolean) {
    val pit = ImageBitmap.imageResource(R.drawable.hearth_pit)
    val logs = ImageBitmap.imageResource(R.drawable.hearth_logs)
    val renderer = remember { HearthRenderer() }
    val clock = if (paused) null else {
        val loop = rememberInfiniteTransition(label = "Campfire")
        loop.animateFloat(0f, Hearth.PERIOD_MS.toFloat(), infiniteRepeatable(
            animation = tween(Hearth.PERIOD_MS.toInt(), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ), label = "Embers")
    }
    Canvas(Modifier.size(124.dp)) {
        val scale = size.minDimension / 128f
        withTransform({
            translate((size.width - size.minDimension) / 2, (size.height - size.minDimension) / 2)
            scale(scale, scale, Offset.Zero)
        }) { renderer.draw(this, clock?.value?.toLong() ?: 0L, pit, logs) }
    }
}

private class HearthRenderer {
    private val fire = Hearth()
    private val path = Path()
    private val fills = arrayOf(
        Brush.verticalGradient(listOf(Color(0xffffad38), Color(0xffff6021), Color(0xfffa3318), Color(0xffdb1433)), 17f, 90f),
        Brush.verticalGradient(listOf(Color(0xffffcc36), Color(0xffff8815), Color(0xffffd84a)), 34f, 89f),
        Brush.verticalGradient(listOf(Color(0xffffd94d), Color(0xfffff4ac)), 48f, 89f),
        Brush.verticalGradient(listOf(Color(0xfffff1ac), Color(0xfffffff3)), 62f, 88f)
    )
    private val embers = arrayOf(Color(0xffffab41), Color(0xffff6927), Color(0xffffdf84))
    private val halo = Brush.radialGradient(listOf(Color(0xafff6815), Color(0x50ff4608), Color(0x00ff3407)), Offset(64f, 66f), 60f)
    private val light = Brush.radialGradient(listOf(Color(0xbaffc145), Color(0x66ff6c19), Color(0x00ff4610)), Offset(64f, 87f), 43f)
    private val artOffset = IntOffset(0, 72)
    private val artSize = IntSize(128, 48)

    fun draw(scope: DrawScope, time: Long, pit: ImageBitmap, logs: ImageBitmap) = with(scope) {
        fire.step(time)
        drawRect(halo, alpha = fire.light)
        drawImage(pit, dstOffset = artOffset, dstSize = artSize)
        fire.sparks.forEachIndexed { i, spark ->
            val color = embers[i % embers.size]
            val center = Offset(spark.x, spark.y)
            drawCircle(color, spark.radius * 2.6f, center, alpha = spark.alpha * .1f)
            val tip = Offset(spark.lean * spark.radius * .6f, -spark.radius)
            drawLine(color, center, center + tip, spark.radius * 1.45f, StrokeCap.Round, alpha = spark.alpha)
        }
        fire.flames.forEachIndexed { layer, points ->
            path.rewind()
            path.moveTo(points[0], points[1])
            for (i in 2 until points.size step 6) {
                path.cubicTo(points[i], points[i+1], points[i+2], points[i+3], points[i+4], points[i+5])
            }
            path.close()
            drawPath(path, fills[layer])
        }
        drawImage(logs, dstOffset = artOffset, dstSize = artSize)
        withTransform({ scale(1f, .48f, Offset(64f, 87f)) }) {
            drawRect(light, alpha = fire.light * .72f)
        }
    }
}