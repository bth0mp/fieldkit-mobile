package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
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
internal fun FireBanner(paused: Boolean, reduced: Boolean, search: () -> Unit) {
    val day by produceState(LocalDate.now()) {
        while (true) { value = LocalDate.now(); delay(30000) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds().drawWithCache {
        val origin = Offset(-12.dp.toPx(), size.height * .81f)
        val contours = List(22) { i ->
            val r = (8 + i * 8).dp.toPx()
            val contour = Path()
            for (j in 0..90) {
                val a = j * .07f
                val n = r * (1f + .05f * cos(a * 5f + i * .15f) + .045f * sin(7 * a))
                val point = origin + Offset(cos(a) * n, sin(a) * n * .91f)
                if (j == 0) contour.moveTo(point.x, point.y) else contour.lineTo(point.x, point.y)
            }
            contour to Violet.copy(.13f - i * .0055f)
        }
        val stroke = Stroke(.7.dp.toPx())
        val fade = Brush.verticalGradient(listOf(Ink.copy(.55f), Color.Transparent, Ink))
        onDrawBehind {
            contours.forEach { (path, tint) -> drawPath(path, tint, style = stroke) }
            drawRect(fade)
        }
    }) {
        val compact = maxWidth < 320.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
        Row(Modifier.fillMaxWidth().heightIn(min = 132.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Fieldkit AI", fontSize = if (compact) 24.sp else 31.sp, letterSpacing = (-1).sp)
                Spacer(Modifier.height(6.dp))
                Text(day.format(DateTimeFormatter.ofPattern("EEE d MMM")), color = Quiet, fontSize = 14.sp)
            }
            Box(if (compact) Modifier.size(82.dp) else Modifier) {
                Campfire(paused, reduced)
            }
            Box(Modifier.background(Panel, CircleShape)) { Action(Mark.Search, "Search library", act = search) }
        }
    }
}
