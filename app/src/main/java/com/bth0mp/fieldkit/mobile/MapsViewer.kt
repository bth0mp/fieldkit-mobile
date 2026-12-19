package com.bth0mp.fieldkit.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.*
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun AreaViewer(area: MapArea, places: List<MapPlace>) = key(area) {
    val r = area.region
    var x by remember { mutableDoubleStateOf(0.5) }
    var y by remember { mutableDoubleStateOf(0.5) }
    var zoom by remember { mutableIntStateOf(1) }
    val aspect = r.width.toFloat() / r.height
    val width = minOf(1f, aspect) * zoom
    val height = minOf(1f, 1f / aspect) * zoom
    val markers = remember(places, area) {
        places.mapNotNull { place ->
            val (lat, lon) = place.point.split(',').map { it.trim().toDouble() }
            val u = (lon - r.west) / (r.east - r.west)
            val v = (r.north - lat) / (r.north - r.south)
            if (r.covered(u, v)) Offset(u.toFloat(), v.toFloat()) else null
        }
    }
    Text("Data ${r.date} · ${r.bytes} bytes · ${r.width} × ${r.height} px")
    Text("Attribution / license: ${r.credit}")
    Text("North ${r.north} · South ${r.south}\nWest ${r.west} · East ${r.east}")
    Text("North up · drag to pan. Yellow dots: saved places. Gray outside or magenta inside: missing coverage.", color = Quiet)
    Canvas(Modifier.fillMaxWidth().heightIn(max = 320.dp).aspectRatio(1f)
        .pointerInput(area, zoom) {
            detectDragGestures { change, delta ->
                change.consume()
                x = (x - delta.x / (size.width * width)).coerceIn(-0.5, 1.5)
                y = (y - delta.y / (size.height * height)).coerceIn(-0.5, 1.5)
            }
        }) {
        drawRect(Color.DarkGray)
        val w = size.width * width
        val h = size.height * height
        val left = center.x - x.toFloat() * w
        val top = center.y - y.toFloat() * h
        clipRect {
            drawImage(area.image, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)), filterQuality = FilterQuality.None)
            for (marker in markers) {
                val at = Offset(left + marker.x * w, top + marker.y * h)
                drawCircle(Color.Black, 6.dp.toPx(), at)
                drawCircle(Color.Yellow, 4.dp.toPx(), at)
            }
        }
        for (axis in listOf(Offset(10.dp.toPx(), 0f), Offset(0f, 10.dp.toPx()))) {
            drawLine(Color.Black, center - axis, center + axis, 4.dp.toPx())
            drawLine(Color.White, center - axis, center + axis, 2.dp.toPx())
        }
    }
    Text(if (!r.covered(x, y)) "Center: coverage unavailable · no tile download"
        else String.format(Locale.US, "Map center only: %.7f,%.7f", r.latitude(y), r.longitude(x)))
    Row {
        TextButton(onClick = { zoom /= 2 }, enabled = zoom > 1) { Text("−") }
        TextButton(onClick = { zoom *= 2 }, enabled = zoom < 16) { Text("+") }
        TextButton(onClick = { x = 0.5; y = 0.5; zoom = 1 }) { Text("Reset ($zoom×)") }
    }
}
