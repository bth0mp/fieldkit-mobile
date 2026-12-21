package com.bth0mp.fieldkit.mobile

import android.graphics.Typeface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

internal data class HomeLayout(val modesPerRow: Int, val tilesPerRow: Int, val stackLabels: Boolean = false)

// Measure the space remaining after insets and page margins, not the device display.
internal fun homeLayout(availableDp: Float, fontScale: Float): HomeLayout {
    val width = availableDp / fontScale.coerceAtLeast(1f)
    return HomeLayout(
        modesPerRow = if (width >= 300f) 4 else 2,
        tilesPerRow = if (width >= 284f) 2 else 1,
        stackLabels = width < 230f
    )
}

internal val TopoShape = RoundedCornerShape(4.dp)
internal val AskBorder = Color(0xff514961)
internal val TopoLabel = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium,
    fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = .6.sp)
internal val TopoMeta = TopoLabel.copy(fontSize = 12.5.sp, lineHeight = 20.sp, letterSpacing = 0.sp)

@Composable
internal fun TopoTitle(text: String, modifier: Modifier = Modifier, size: Int = 36) {
    val condensed = remember { FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD)) }
    BasicText(text.uppercase(), modifier.semantics { heading() }, maxLines = 1,
        style = TextStyle(color = Color.White, fontFamily = condensed, fontWeight = FontWeight.Bold,
            letterSpacing = .7.sp), autoSize = TextAutoSize.StepBased(20.sp, size.sp, 1.sp))
}

// One stationary path for the whole surface. Only a size/density change needs new curves.
internal fun Modifier.topoContours() = drawWithCache {
    val sx = size.width / 412f
    val sy = size.height / 870f
    val contours = Path().apply {
        repeat(30) { k ->
            val y = -60 + 34 * k + 5 * (k % 3)
            val a = 46 + 6 * (k % 4)
            val b = 30 + 5 * (k % 5)
            moveTo(-20 * sx, (y + 40) * sy)
            cubicTo(60 * sx, (y + 40 - a) * sy, 120 * sx, (y + 40 - a) * sy, 190 * sx, (y + 26) * sy)
            cubicTo(260 * sx, (y + 12 + a) * sy, 310 * sx, (y + 50 + b) * sy, 440 * sx, (y - 10) * sy)
        }
    }
    val stroke = Stroke(1.dp.toPx())
    onDrawBehind { drawPath(contours, Color.White.copy(alpha = .06f), style = stroke) }
}
