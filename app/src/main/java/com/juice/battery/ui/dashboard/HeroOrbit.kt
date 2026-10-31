package com.juice.battery.ui.dashboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.model.TempUnit
import com.juice.battery.ui.components.AnimatedNumber
import com.juice.battery.ui.components.BatteryGlyph
import com.juice.battery.ui.components.BatteryRing
import com.juice.battery.ui.components.RingStyle
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Format
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The phone in the middle, connected devices orbiting around it, each with its own ring. */
@Composable
fun HeroOrbit(
    phone: UnifiedDevice?,
    satellites: List<UnifiedDevice>,
    tempUnit: TempUnit,
    onOpenDevice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Juice.colors
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessVeryLow))
    }
    val transition = rememberInfiniteTransition(label = "orbit")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(90_000, easing = LinearEasing)),
        label = "spin"
    )
    val bob by transition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "bob"
    )

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(360.dp)
    ) {
        val satelliteRing = 62.dp
        val satelliteBox = 92.dp
        val centerSize = min(maxWidth * 0.5f, 196.dp)
        val orbitRadius: Dp = min(maxWidth, maxHeight) / 2 - satelliteBox / 2 + 4.dp
        val count = satellites.size
        val angles = remember(count) { orbitAngles(count) }

        Canvas(modifier = Modifier.matchParentSize()) {
            val r = orbitRadius.toPx() * appear.value
            rotate(spin) {
                drawCircle(
                    color = c.outline.copy(alpha = 0.55f),
                    radius = r,
                    center = center,
                    style = Stroke(
                        width = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 9.dp.toPx()))
                    )
                )
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(c.forLevel(phone?.level).copy(alpha = 0.18f * c.glow), c.bgBottom.copy(alpha = 0f)),
                    center = center,
                    radius = centerSize.toPx() * 0.9f
                ),
                radius = centerSize.toPx() * 0.9f,
                center = center
            )
            satellites.forEachIndexed { i, d ->
                val a = Math.toRadians(angles[i].toDouble())
                val end = Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
                val tint = if (d.status == DeviceStatus.REMINDER) c.violet else c.forLevel(d.level)
                drawLine(
                    brush = Brush.linearGradient(
                        colors = listOf(tint.copy(alpha = 0f), tint.copy(alpha = 0.45f * c.glow + 0.1f)),
                        start = center,
                        end = end
                    ),
                    start = center,
                    end = end,
                    strokeWidth = 1.5.dp.toPx()
                )
            }
        }

        // The phone.
        val phoneLevel = phone?.level
        val phoneInteraction = remember { MutableInteractionSource() }
        BatteryRing(
            level = phoneLevel,
            charging = phone?.charging ?: false,
            stroke = 13.dp,
            description = phone?.let {
                "This phone, ${it.level ?: "unknown"} percent" + if (it.charging) ", charging" else ""
            },
            modifier = Modifier
                .align(Alignment.Center)
                .size(centerSize)
                .clickable(
                    interactionSource = phoneInteraction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = "Open phone details"
                ) { phone?.let { onOpenDevice(it.key) } }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (phoneLevel != null) {
                    AnimatedNumber(
                        value = phoneLevel,
                        style = MaterialTheme.typography.displaySmall,
                        color = c.text
                    )
                } else {
                    Text("—", style = MaterialTheme.typography.displaySmall, color = c.textMuted)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BatteryGlyph(level = phoneLevel, charging = phone?.charging ?: false, size = 14.dp)
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = when {
                            phone == null -> "This phone"
                            phone.charging -> phone.plugType ?: "Charging"
                            else -> "This phone"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = c.textMuted
                    )
                }
                phone?.temperatureC?.let {
                    Text(
                        text = Format.temperature(it, tempUnit),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted
                    )
                }
            }
        }

        // The devices around it.
        satellites.forEachIndexed { i, d ->
            val angle = angles[i]
            val phase = (i % 3) - 1
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset {
                        val r = orbitRadius.toPx() * appear.value
                        val a = Math.toRadians(angle.toDouble())
                        IntOffset(
                            x = (r * cos(a)).roundToInt(),
                            y = (r * sin(a) + bob * phase * 3.dp.toPx()).roundToInt()
                        )
                    }
                    .size(satelliteBox)
            ) {
                Satellite(d, ringSize = satelliteRing, onClick = { onOpenDevice(d.key) })
            }
        }

        if (satellites.isEmpty() && phone != null) {
            Text(
                text = "No devices connected",
                style = MaterialTheme.typography.labelMedium,
                color = c.textMuted,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun Satellite(d: UnifiedDevice, ringSize: Dp, onClick: () -> Unit) {
    val c = Juice.colors
    val reminder = d.status == DeviceStatus.REMINDER && d.reminder != null
    val style = when {
        reminder -> RingStyle.REMINDER
        d.level != null -> RingStyle.LIVE
        else -> RingStyle.UNKNOWN
    }
    val tint = when (style) {
        RingStyle.REMINDER -> c.violet
        RingStyle.LIVE -> c.forLevel(d.level)
        RingStyle.UNKNOWN -> c.textMuted
    }
    val label = when {
        reminder -> d.reminder?.daysSinceCharge?.let { "${it.toInt()}d" } ?: "—"
        d.level != null -> "${d.level}%"
        else -> "—"
    }
    val description = buildString {
        append(d.name)
        append(", ")
        append(
            when {
                reminder -> "${d.reminder?.daysSinceCharge?.toInt() ?: 0} days since charge"
                d.level != null -> "${d.level} percent"
                else -> "battery unknown"
            }
        )
        if (d.charging) append(", charging")
    }
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        BatteryRing(
            level = d.level,
            charging = d.charging,
            style = style,
            reminderFraction = d.reminder?.usedFraction,
            reminderSegments = d.reminder?.typicalDays?.roundToInt() ?: 10,
            stroke = 5.dp,
            description = description,
            modifier = Modifier.size(ringSize)
        ) {
            Icon(
                imageVector = JuiceIcons.forType(d.type),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(ringSize * 0.36f)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            textAlign = TextAlign.Center
        )
        Text(
            text = d.name,
            style = MaterialTheme.typography.labelSmall,
            color = c.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/** Spreads satellites evenly around the phone, starting at the top. */
private fun orbitAngles(count: Int): List<Float> = when (count) {
    0 -> emptyList()
    1 -> listOf(-90f)
    2 -> listOf(-150f, -30f)
    else -> List(count) { i -> -90f + i * 360f / count }
}
