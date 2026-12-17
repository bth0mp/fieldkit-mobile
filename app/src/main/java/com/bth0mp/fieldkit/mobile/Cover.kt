package com.bth0mp.fieldkit.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

@Composable
fun Campfire() {
    val flicker = rememberInfiniteTransition(label = "Fire")
    val phase by flicker.animateFloat(0f, 1f, infiniteRepeatable(tween(880), RepeatMode.Reverse), label = "Flame")
    Canvas(Modifier.size(124.dp)) {
        withTransform({ scale(size.width / 124f, size.height / 124f, Offset.Zero) }) {
            val ember = Color(0xffff631f)
            val c = Offset(62f, 64f)
            drawCircle(Brush.radialGradient(listOf(ember.copy(.28f), Color.Transparent), c, 60f), 60f, c)
            repeat(3) { drawCircle(ember.copy(.21f - .05f * it), 35f + it * 12f, c, style = Stroke(.7f)) }
            for (s in listOf(-1, 1)) {
                val start = Offset(62f - s * 22, 85f)
                val end = Offset(62f + s * 22, 95f)
                drawLine(Color(0xff783c2b), start, end, 8f, StrokeCap.Round)
                drawLine(Color(0xffd77948), start, end, 2f, StrokeCap.Round)
                drawCircle(Color(0xffffb271), 3.5f, end)
            }
            val f = phase * 6f
            val flame = Path().apply {
                moveTo(61f, 85f)
                cubicTo(33f, 83f, 42f, 61f, 44f, 52f + f)
                quadraticTo(47f, 60f, 51f, 59f)
                cubicTo(45f, 44f, 66f + f, 39f, 58f + f, 21f)
                cubicTo(82f, 37f, 64f, 51f, 74f, 56f)
                quadraticTo(79f, 53f, 80f, 44f - f)
                cubicTo(92f, 65f, 82f, 86f, 61f, 85f)
            }
            drawPath(flame, Brush.verticalGradient(listOf(Color(0xffffbf47), ember, Color(0xffef3524)), 23f, 86f))
            drawPath(Path().apply {
                moveTo(62f, 84f); cubicTo(44f, 79f, 66f, 60f, 59f, 48f - f)
                cubicTo(83f, 72f, 70f, 83f, 62f, 84f)
            }, Color(0xffffe298))
            drawCircle(ember, 1.5f, Offset(42f + f, 38f - f))
            drawCircle(Color(0xffffbf47), 1f, Offset(77f, 18f + f))
        }
    }
}
