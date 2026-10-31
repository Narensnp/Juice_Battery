package com.juice.battery.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Format
import kotlin.math.abs

data class ChartPoint(val time: Long, val level: Int, val charging: Boolean)

data class ChartSeries(val label: String, val color: Color, val points: List<ChartPoint>, val fill: Boolean)

/**
 * A lightweight battery history chart drawn with Compose Canvas: smooth line, gradient fill,
 * charging spans highlighted, and drag-to-scrub to read exact values.
 */
@Composable
fun HistoryChart(
    series: List<ChartSeries>,
    start: Long,
    end: Long,
    weekView: Boolean,
    modifier: Modifier = Modifier
) {
    val c = Juice.colors
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = c.textMuted)
    val tooltipStyle = MaterialTheme.typography.labelMedium.copy(color = c.text)
    var touchX by remember { mutableStateOf<Float?>(null) }
    val hasData = series.any { it.points.isNotEmpty() }
    val summary = series.joinToString("; ") { s ->
        val last = s.points.lastOrNull()
        "${s.label}: " + (last?.let { "${it.level} percent at ${Format.clock(it.time)}" } ?: "no data")
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp)
            .semantics { contentDescription = "Battery history chart. $summary" }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { offset ->
                    touchX = offset.x
                    tryAwaitRelease()
                    touchX = null
                })
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset -> touchX = offset.x },
                    onDragEnd = { touchX = null },
                    onDragCancel = { touchX = null }
                ) { change, _ ->
                    touchX = change.position.x
                }
            }
    ) {
        val left = 34.dp.toPx()
        val right = 8.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = 22.dp.toPx()
        val w = size.width - left - right
        val h = size.height - top - bottom
        if (w <= 0f || h <= 0f) return@Canvas
        val span = (end - start).coerceAtLeast(1L).toFloat()

        fun x(t: Long): Float = left + ((t - start) / span).coerceIn(0f, 1f) * w
        fun y(level: Int): Float = top + (1f - level.coerceIn(0, 100) / 100f) * h

        // Grid + Y labels.
        for (level in listOf(0, 25, 50, 75, 100)) {
            val yy = y(level)
            drawLine(
                color = c.outline.copy(alpha = if (level % 50 == 0) 0.6f else 0.3f),
                start = Offset(left, yy),
                end = Offset(left + w, yy),
                strokeWidth = 1f,
                pathEffect = if (level % 50 == 0) null else PathEffect.dashPathEffect(floatArrayOf(6f, 8f))
            )
            if (level % 50 == 0) {
                val text = "$level%"
                val layout = measurer.measure(text, labelStyle)
                drawText(layout, topLeft = Offset(left - layout.size.width - 6.dp.toPx(), yy - layout.size.height / 2f))
            }
        }

        // X labels.
        val ticks = if (weekView) 7 else 4
        for (i in 0..ticks) {
            val t = start + ((end - start) * i / ticks)
            val text = if (weekView) Format.day(t) else Format.clock(t)
            val layout = measurer.measure(text, labelStyle)
            val xx = x(t) - layout.size.width / 2f
            drawText(
                layout,
                topLeft = Offset(xx.coerceIn(0f, size.width - layout.size.width), top + h + 6.dp.toPx())
            )
        }

        if (!hasData) {
            val layout = measurer.measure("No history yet — it builds up while Juice runs", labelStyle)
            drawText(
                layout,
                topLeft = Offset(left + (w - layout.size.width) / 2f, top + h / 2f - layout.size.height / 2f)
            )
            return@Canvas
        }

        // Charging spans of the first series as soft bands.
        series.firstOrNull()?.let { main ->
            var spanStart: Long? = null
            main.points.forEachIndexed { i, p ->
                if (p.charging && spanStart == null) spanStart = p.time
                val endOfSpan = !p.charging || i == main.points.lastIndex
                val s0 = spanStart
                if (s0 != null && endOfSpan) {
                    val x0 = x(s0)
                    val x1 = x(if (p.charging) end else p.time)
                    drawRoundRect(
                        color = c.cyan.copy(alpha = 0.08f),
                        topLeft = Offset(x0, top),
                        size = Size((x1 - x0).coerceAtLeast(2f), h),
                        cornerRadius = CornerRadius(6.dp.toPx())
                    )
                    spanStart = null
                }
            }
        }

        for (s in series) {
            if (s.points.isEmpty()) continue
            val pts = s.points.map { Offset(x(it.time), y(it.level)) }
            val line = Path().apply {
                moveTo(pts.first().x, pts.first().y)
                for (i in 1 until pts.size) {
                    // Step-ish curve: battery values change in steps; a short ease keeps it smooth.
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    val midX = (prev.x + cur.x) / 2f
                    cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                }
                // Extend the last value to "now".
                val lastX = x(end)
                if (lastX > pts.last().x) lineTo(lastX, pts.last().y)
            }
            if (s.fill) {
                val area = Path().apply {
                    addPath(line)
                    lineTo(maxOf(x(end), pts.last().x), top + h)
                    lineTo(pts.first().x, top + h)
                    close()
                }
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(
                        colors = listOf(s.color.copy(alpha = 0.32f * c.glow + 0.06f), s.color.copy(alpha = 0f)),
                        startY = top,
                        endY = top + h
                    )
                )
            }
            drawPath(
                path = line,
                color = s.color.copy(alpha = 0.25f * c.glow),
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = line,
                color = s.color,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            val last = pts.last()
            drawCircle(color = s.color.copy(alpha = 0.3f), radius = 7.dp.toPx(), center = last)
            drawCircle(color = s.color, radius = 3.5.dp.toPx(), center = last)
        }

        // Scrubbing tooltip.
        val tx = touchX
        if (tx != null && tx >= left && tx <= left + w) {
            drawLine(
                color = c.text.copy(alpha = 0.4f),
                start = Offset(tx, top),
                end = Offset(tx, top + h),
                strokeWidth = 1.5f
            )
            val time = start + (((tx - left) / w) * span).toLong()
            val parts = series.mapNotNull { s ->
                val nearest = s.points.minByOrNull { abs(it.time - time) } ?: return@mapNotNull null
                drawCircle(color = s.color, radius = 5.dp.toPx(), center = Offset(x(nearest.time), y(nearest.level)))
                if (series.size > 1) "${s.label} ${nearest.level}%" else "${nearest.level}%"
            }
            val text = (if (weekView) Format.dayTime(time) else Format.clock(time)) + "  ·  " + parts.joinToString("  ")
            val layout = measurer.measure(text, tooltipStyle)
            val boxW = layout.size.width + 16.dp.toPx()
            val boxH = layout.size.height + 10.dp.toPx()
            val bx = (tx - boxW / 2f).coerceIn(0f, size.width - boxW)
            drawRoundRect(
                color = c.surfaceHigh,
                topLeft = Offset(bx, 0f),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(10.dp.toPx())
            )
            drawText(layout, topLeft = Offset(bx + 8.dp.toPx(), 5.dp.toPx()))
        }
    }
}
