package com.bth0mp.fieldkit.mobile

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.delay

@Composable
internal fun FireBanner(search: () -> Unit) {
    val day by produceState(LocalDate.now()) {
        while (true) { value = LocalDate.now(); delay(30000) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().drawBehind {
        val origin = Offset(-12.dp.toPx(), size.height * .81f)
        repeat(22) { i ->
            val r = (8 + i * 8).dp.toPx()
            val contour = Path()
            for (j in 0..90) {
                val a = j * .07f
                val n = r * (1f + .05f * cos(a * 5f + i * .15f) + .045f * sin(7 * a))
                val point = origin + Offset(cos(a) * n, sin(a) * n * .91f)
                if (j == 0) contour.moveTo(point.x, point.y) else contour.lineTo(point.x, point.y)
            }
            drawPath(contour, Violet.copy(.13f - i * .0055f), style = Stroke(.7.dp.toPx()))
        }
        drawRect(Brush.verticalGradient(listOf(Ink.copy(.55f), Color.Transparent, Ink)))
    }) {
        val compact = maxWidth < 320.dp
        Row(Modifier.fillMaxWidth().heightIn(min = 132.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Fieldkit AI", fontSize = if (compact) 24.sp else 31.sp, letterSpacing = (-1).sp)
                Spacer(Modifier.height(6.dp))
                Text(day.format(DateTimeFormatter.ofPattern("EEE d MMM")), color = Quiet, fontSize = 14.sp)
            }
            FirePit(if (compact) 82.dp else 122.dp)
            Box(Modifier.background(Panel, CircleShape)) { Action(Mark.Search, "Search library", act = search) }
        }
    }
}

@Composable
private fun FirePit(side: Dp) {
    val motion = rememberInfiniteTransition(label = "Embers")
    val time by motion.animateFloat(0f, 6.2831855f, infiniteRepeatable(tween(3400, easing = LinearEasing)), label = "Firelight")
    Canvas(Modifier.size(side)) {
        val t = time
        val sway = 3f * sin(2 * t) + 1.8f * cos(5 * t)
        withTransform({ scale(size.width / 128, size.height / 128, Offset.Zero) }) {
            val c = Offset(64f, 69f)
            drawCircle(Brush.radialGradient(listOf(Color(0x80ff7630), Color(0x30ff7520), Color.Transparent), c, 64f), 64f, c)
            fun rock(i: Int) {
                val angle = i * PI.toFloat() / 8
                val x = 64f + 40f * cos(angle)
                val y = 96f + 8f * sin(angle)
                val stone = Path().apply {
                    moveTo(x-9, y); lineTo(x-5, y-5); lineTo(x+5, y-4); lineTo(x+9, y+2); lineTo(x+4, y+6); lineTo(x-7, y+5); close()
                }
                drawPath(stone, if (i % 2 == 0) Color(0xff494044) else Color(0xff615455))
                drawLine(Color(0xff93644c), Offset(x-4,y-4), Offset(x+4,y-3), 1.4f)
            }
            for (i in 8..15) rock(i)
            for (i in 0..1) {
                val drift = 6f * sin(t + i * 3)
                drawPath(Path().apply {
                    moveTo(53f + i * 15, 39f - i * 10)
                    relativeCubicTo(13f + drift, -13f, -16f, -16f, drift, -27f)
                    relativeCubicTo(-8f, 12f, 21f - drift, 15f, -drift, 27f)
                }, Color(0x789992a1))
            }
            drawPath(Path().apply {
                moveTo(64f, 94f); cubicTo(40f, 93f, 34f, 75f, 43f, 56f + sway)
                quadraticTo(44f, 67f, 51f, 68f); cubicTo(45f, 53f, 70f + sway, 47f, 60f + sway, 29f)
                cubicTo(85f, 45f, 67f, 54f, 78f, 64f); quadraticTo(83f, 60f, 82f, 51f - sway)
                cubicTo(98f, 75f, 86f, 95f, 64f, 94f)
            }, Brush.verticalGradient(listOf(Color(0xffffa43e), Color(0xffff4b16), Color(0xffea3920)), 35f, 90f))
            drawPath(Path().apply {
                moveTo(65f,93f); quadraticTo(44f,86f,51f,69f); lineTo(57f,76f)
                quadraticTo(66f,66f,63f-sway,51f); cubicTo(73f,68f,89f,84f,65f,93f)
            }, Color(0xffffb32f))
            drawPath(Path().apply { moveTo(57f,87f); lineTo(65f+sway,70f); lineTo(73f,88f); close() }, Color(0xffffed9b))
            for (i in 0..4) {
                val age = (t / 6.2831855f + i * .2f) % 1f
                drawCircle(Color(0xffffb24a).copy(1f-age), 1.35f,
                    Offset(64f + (if (i % 2 == 0) 28f else -28f) + sin(t+i)*4f, 79f-53f*age))
            }
            for (i in 0..7) rock(i)
            for (s in listOf(-1f,1f)) {
                val a = Offset(64f-27*s, 86f); val b = Offset(64f+27*s, 97f)
                drawLine(Color(0xfff08143),a,b,14f,StrokeCap.Round)
                drawLine(Color(0xff361d1d),a,b,11f,StrokeCap.Round)
                drawLine(Color(0xffaa5438),a,Offset(64f,91f),1f,StrokeCap.Round)
                drawCircle(Color(0xfff79954),6f,b); drawCircle(Color(0xff94472f),3f,b,style=Stroke(1.4f))
            }
        }
    }
}
