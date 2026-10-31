package com.juice.battery.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juice.battery.ui.theme.Juice
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class RingStyle {
    /** A live percentage. */
    LIVE,

    /** "Days since charge" for charge-reminder devices: a segmented ring, visibly different. */
    REMINDER,

    /** No value yet. */
    UNKNOWN
}

/**
 * The glowing battery ring used everywhere in Juice.
 *  - fills with a spring when the level changes,
 *  - a flowing highlight runs along the ring while charging,
 *  - the glow pulses slowly when the battery is low,
 *  - reminder devices get a segmented ring that fills with days since the last charge.
 */
@Composable
fun BatteryRing(
    level: Int?,
    charging: Boolean,
    modifier: Modifier = Modifier,
    stroke: Dp = 10.dp,
    style: RingStyle = if (level == null) RingStyle.UNKNOWN else RingStyle.LIVE,
    reminderFraction: Float? = null,
    reminderSegments: Int = 10,
    colorOverride: Color? = null,
    description: String? = null,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val c = Juice.colors
    val overdue = style == RingStyle.REMINDER && (reminderFraction ?: 0f) >= 1f
    val target = when (style) {
        RingStyle.LIVE -> (level ?: 0).coerceIn(0, 100) / 100f
        RingStyle.REMINDER -> (reminderFraction ?: 0f).coerceIn(0f, 1f)
        RingStyle.UNKNOWN -> 0f
    }
    val progress by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessVeryLow),
        label = "ringProgress"
    )
    val baseColor = colorOverride ?: when (style) {
        RingStyle.LIVE -> c.forLevel(level)
        RingStyle.REMINDER -> if (overdue) c.red else c.violet
        RingStyle.UNKNOWN -> c.textMuted
    }
    val ringColor by animateColorAsState(baseColor, animationSpec = tween(700), label = "ringColor")

    val low = style == RingStyle.LIVE && level != null && level < 20 && !charging
    val showFlow = style == RingStyle.LIVE && charging
    val transition = rememberInfiniteTransition(label = "ringFx")
    val flow = if (showFlow) {
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
            label = "flow"
        ).value
    } else {
        0f
    }
    val pulse = if (low || overdue) {
        transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse"
        ).value
    } else {
        1f
    }

    val semanticsModifier = if (description != null) {
        Modifier.semantics { contentDescription = description }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(semanticsModifier)
            .drawBehind {
                val sw = stroke.toPx()
                val pad = sw * 1.6f
                val diameter = size.minDimension - pad * 2
                if (diameter <= 0f) return@drawBehind
                val arcSize = Size(diameter, diameter)
                val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)

                when (style) {
                    RingStyle.REMINDER -> drawSegments(
                        segments = reminderSegments.coerceIn(3, 30),
                        filledFraction = progress,
                        color = ringColor,
                        track = c.track,
                        topLeft = topLeft,
                        arcSize = arcSize,
                        strokeWidth = sw,
                        glow = c.glow * pulse
                    )

                    RingStyle.UNKNOWN -> drawArc(
                        color = c.track,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = sw,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(sw * 0.15f, sw * 1.3f))
                        )
                    )

                    RingStyle.LIVE -> drawLive(
                        progress = progress,
                        color = ringColor,
                        track = c.track,
                        topLeft = topLeft,
                        arcSize = arcSize,
                        strokeWidth = sw,
                        glow = c.glow * (if (low) pulse else 1f),
                        flow = if (showFlow) flow else null
                    )
                }
            },
        contentAlignment = Alignment.Center,
        content = content
    )
}

private fun DrawScope.drawLive(
    progress: Float,
    color: Color,
    track: Color,
    topLeft: Offset,
    arcSize: Size,
    strokeWidth: Float,
    glow: Float,
    flow: Float?
) {
    drawArc(
        color = track,
        startAngle = 0f,
        sweepAngle = 360f,
        useCenter = false,
        topLeft = topLeft,
        size = arcSize,
        style = Stroke(width = strokeWidth)
    )
    val sweep = 360f * progress
    if (sweep <= 0.5f) return

    // Soft outer glow: a few wider, fainter strokes underneath.
    rotate(-90f) {
        for (k in 1..3) {
            drawArc(
                color = color.copy(alpha = (0.11f / k) * glow),
                startAngle = 0f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth * (1f + k * 0.9f), cap = StrokeCap.Round)
            )
        }
        drawArc(
            brush = Brush.sweepGradient(
                0f to color.copy(alpha = 0.55f),
                progress.coerceAtLeast(0.01f) to color,
                center = center
            ),
            startAngle = 0f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        // Charging: a bright highlight flows along the filled part of the ring.
        if (flow != null) {
            val segment = minOf(42f, sweep)
            val start = (sweep - segment) * flow
            drawArc(
                color = Color.White.copy(alpha = 0.55f),
                startAngle = start,
                sweepAngle = segment,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth * 0.55f, cap = StrokeCap.Round)
            )
            drawArc(
                color = color.copy(alpha = 0.35f * glow),
                startAngle = start,
                sweepAngle = segment,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth * 2.4f, cap = StrokeCap.Round)
            )
        }
    }

    // Glowing tip at the end of the arc.
    val radius = arcSize.width / 2f
    val angle = Math.toRadians((sweep - 90f).toDouble())
    val tip = Offset(
        x = topLeft.x + radius + (radius * cos(angle)).toFloat(),
        y = topLeft.y + radius + (radius * sin(angle)).toFloat()
    )
    drawCircle(color = color.copy(alpha = 0.28f * glow), radius = strokeWidth * 1.25f, center = tip)
    drawCircle(color = color, radius = strokeWidth * 0.5f, center = tip)
}

private fun DrawScope.drawSegments(
    segments: Int,
    filledFraction: Float,
    color: Color,
    track: Color,
    topLeft: Offset,
    arcSize: Size,
    strokeWidth: Float,
    glow: Float
) {
    val gap = 7f
    val each = 360f / segments
    val filled = (filledFraction * segments).roundToInt().coerceIn(0, segments)
    rotate(-90f) {
        for (i in 0 until segments) {
            val start = i * each + gap / 2f
            val sweep = each - gap
            val isFilled = i < filled
            if (isFilled) {
                drawArc(
                    color = color.copy(alpha = 0.16f * glow),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth * 2.2f, cap = StrokeCap.Butt)
                )
            }
            drawArc(
                color = if (isFilled) color else track,
                startAngle = start,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
            )
        }
    }
}
