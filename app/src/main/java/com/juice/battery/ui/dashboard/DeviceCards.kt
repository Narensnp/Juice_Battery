package com.juice.battery.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.ReminderInfo
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.model.TempUnit
import com.juice.battery.ui.components.AnimatedNumber
import com.juice.battery.ui.components.BatteryGlyph
import com.juice.battery.ui.components.BatteryRing
import com.juice.battery.ui.components.DeviceIconBadge
import com.juice.battery.ui.components.JuiceCard
import com.juice.battery.ui.components.Pill
import com.juice.battery.ui.components.RingStyle
import com.juice.battery.ui.components.SourceChip
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Format
import kotlin.math.roundToInt

/** Picks the right card layout for a device. */
@Composable
fun DeviceCard(
    device: UnifiedDevice,
    tempUnit: TempUnit,
    onOpen: () -> Unit,
    onJustCharged: () -> Unit,
    onUseReminders: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        device.airPods != null && !device.isPhone -> AirPodsCard(device, device.airPods, onOpen, modifier)
        device.status == DeviceStatus.REMINDER && device.reminder != null ->
            ReminderCard(device, device.reminder, onOpen, onJustCharged, modifier)
        else -> StandardCard(device, tempUnit, onOpen, onUseReminders, modifier)
    }
}

@Composable
private fun StandardCard(
    d: UnifiedDevice,
    tempUnit: TempUnit,
    onOpen: () -> Unit,
    onUseReminders: () -> Unit,
    modifier: Modifier
) {
    val c = Juice.colors
    val tint = c.forLevel(d.level)
    JuiceCard(modifier = modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open ${d.name}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceIconBadge(type = d.type, tint = if (d.level != null) tint else c.textMuted)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = d.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                StatusLine(d, tempUnit)
            }
            Spacer(Modifier.width(10.dp))
            MiniRing(d)
        }
        if (d.status == DeviceStatus.NO_BATTERY_SHARED) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "This device doesn't share its battery with other apps.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted
            )
            TextButton(onClick = onUseReminders) {
                Icon(JuiceIcons.AddAlert, contentDescription = null, tint = c.violet, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Track with charge reminders", color = c.violet, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun StatusLine(d: UnifiedDevice, tempUnit: TempUnit) {
    val c = Juice.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        when (d.status) {
            DeviceStatus.LIVE -> {
                BatteryGlyph(level = d.level, charging = d.charging, size = 15.dp)
                SourceChip(d.source)
                Text(
                    text = when {
                        d.isPhone && d.charging -> "Charging" + (d.plugType?.let { " · $it" } ?: "")
                        d.isPhone -> Format.temperature(d.temperatureC, tempUnit)
                        d.charging -> "Charging"
                        !d.connected && d.airPodsNearby -> "Nearby"
                        else -> Format.ago(d.updatedAt)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (d.charging) c.cyan else c.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            DeviceStatus.CHECKING -> {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp, color = c.textMuted)
                Text("Checking battery sources…", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }

            DeviceStatus.NO_BATTERY_SHARED -> {
                Icon(JuiceIcons.LinkOff, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(14.dp))
                Text("Connected · no battery info", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }

            DeviceStatus.DISCONNECTED -> {
                BatteryGlyph(level = d.level, charging = false, size = 15.dp)
                Text(
                    text = "Last seen ${Format.ago(d.lastSeen)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.textMuted,
                    maxLines = 1
                )
            }

            DeviceStatus.REMINDER -> {
                Text("Charge reminder", style = MaterialTheme.typography.bodySmall, color = c.violet)
            }
        }
    }
}

@Composable
private fun MiniRing(d: UnifiedDevice) {
    val c = Juice.colors
    val level = d.level
    val dim = !d.connected && !d.airPodsNearby && !d.isPhone
    BatteryRing(
        level = level,
        charging = d.charging && !dim,
        stroke = 5.dp,
        description = "${d.name}: " + (level?.let { "$it percent" } ?: "battery unknown"),
        modifier = Modifier
            .size(62.dp)
            .alpha(if (dim) 0.55f else 1f)
    ) {
        if (level != null) {
            AnimatedNumber(
                value = level,
                style = MaterialTheme.typography.labelLarge,
                color = c.text
            )
        } else {
            Text("—", style = MaterialTheme.typography.labelLarge, color = c.textMuted)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// AirPods: two pods and a case, each with its own mini ring.
// ---------------------------------------------------------------------------------------------

@Composable
private fun AirPodsCard(d: UnifiedDevice, ap: AirPodsState, onOpen: () -> Unit, modifier: Modifier) {
    val c = Juice.colors
    JuiceCard(modifier = modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open ${d.name}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceIconBadge(type = d.type, tint = c.forLevel(d.level))
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = d.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SourceChip(d.source)
                    when {
                        d.connected -> Pill("Connected", c.green)
                        d.airPodsNearby -> Pill("Nearby", c.cyan)
                        else -> Text(
                            "Last seen ${Format.ago(d.lastSeen)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.textMuted
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (ap.single) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                PodTile(
                    label = "Headphones",
                    icon = JuiceIcons.Headphones,
                    level = ap.left.level,
                    charging = ap.left.charging,
                    inEar = null,
                    updatedAt = ap.left.updatedAt,
                    ringSize = 84.dp,
                    modifier = Modifier.width(140.dp)
                )
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PodTile(
                    label = "Left",
                    icon = JuiceIcons.Pod,
                    level = ap.left.level,
                    charging = ap.left.charging,
                    inEar = ap.left.inEar,
                    updatedAt = ap.left.updatedAt,
                    modifier = Modifier.weight(1f)
                )
                PodTile(
                    label = "Right",
                    icon = JuiceIcons.Pod,
                    level = ap.right.level,
                    charging = ap.right.charging,
                    inEar = ap.right.inEar,
                    updatedAt = ap.right.updatedAt,
                    mirrorIcon = true,
                    modifier = Modifier.weight(1f)
                )
                PodTile(
                    label = "Case",
                    icon = JuiceIcons.Case,
                    level = ap.case.level,
                    charging = ap.case.charging,
                    inEar = null,
                    updatedAt = ap.case.updatedAt,
                    showUpdated = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "AirPods report battery in 10% steps.",
            style = MaterialTheme.typography.labelSmall,
            color = c.textMuted.copy(alpha = 0.8f),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PodTile(
    label: String,
    icon: ImageVector,
    level: Int?,
    charging: Boolean,
    inEar: Boolean?,
    updatedAt: Long?,
    modifier: Modifier = Modifier,
    ringSize: Dp = 72.dp,
    mirrorIcon: Boolean = false,
    showUpdated: Boolean = false
) {
    val c = Juice.colors
    val description = buildString {
        append(label)
        append(": ")
        append(level?.let { "$it percent" } ?: "unknown")
        if (charging) append(", charging")
        if (inEar == true) append(", in ear")
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceHigh.copy(alpha = if (c.isDark) 0.6f else 1f))
            .padding(vertical = 12.dp, horizontal = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        BatteryRing(
            level = level,
            charging = charging,
            stroke = 5.dp,
            modifier = Modifier.size(ringSize)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (level != null) c.forLevel(level) else c.textMuted,
                modifier = Modifier
                    .size(ringSize * 0.38f)
                    .graphicsLayer { scaleX = if (mirrorIcon) -1f else 1f }
            )
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textMuted)
        if (level != null) {
            AnimatedNumber(value = level, style = MaterialTheme.typography.titleMedium, color = c.text)
        } else {
            Text("—", style = MaterialTheme.typography.titleMedium, color = c.textMuted)
        }
        when {
            charging -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(JuiceIcons.Bolt, contentDescription = null, tint = c.cyan, modifier = Modifier.size(12.dp))
                Text("Charging", style = MaterialTheme.typography.labelSmall, color = c.cyan)
            }
            inEar == true -> InEarIndicator()
            showUpdated && updatedAt != null -> Text(
                Format.ago(updatedAt),
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted,
                maxLines = 1
            )
            else -> Text(
                if (inEar == false) "Out" else " ",
                style = MaterialTheme.typography.labelSmall,
                color = c.textMuted
            )
        }
    }
}

@Composable
private fun InEarIndicator() {
    val c = Juice.colors
    val transition = rememberInfiniteTransition(label = "inEar")
    val glow by transition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Reverse),
        label = "inEarGlow"
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .alpha(glow)
                .clip(CircleShape)
                .background(c.green)
        )
        Spacer(Modifier.width(4.dp))
        Text("In ear", style = MaterialTheme.typography.labelSmall, color = c.green)
    }
}

// ---------------------------------------------------------------------------------------------
// Charge reminder devices (e.g. Galaxy Fit3 when it doesn't share its battery).
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReminderCard(
    d: UnifiedDevice,
    info: ReminderInfo,
    onOpen: () -> Unit,
    onJustCharged: () -> Unit,
    modifier: Modifier
) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    val overdue = (info.usedFraction ?: 0f) >= 1f
    JuiceCard(modifier = modifier.fillMaxWidth(), onClick = onOpen, onClickLabel = "Open ${d.name}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeviceIconBadge(type = d.type, tint = c.violet)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = d.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = reminderSummary(info),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (overdue) c.red else c.textMuted
                )
            }
            Spacer(Modifier.width(10.dp))
            BatteryRing(
                level = null,
                charging = false,
                style = RingStyle.REMINDER,
                reminderFraction = info.usedFraction ?: 0f,
                reminderSegments = info.typicalDays.roundToInt().coerceIn(3, 30),
                stroke = 5.dp,
                description = reminderSummary(info),
                modifier = Modifier.size(62.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = info.daysSinceCharge?.let { "${it.toInt()}" } ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (overdue) c.red else c.violet
                    )
                    Text("days", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                }
            }
        }
        AnimatedVisibility(visible = d.isFit3 || d.noSourceWorks) {
            Text(
                text = "This device doesn't share its battery with other apps, so Juice reminds you when it's likely to need a charge.",
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted,
                modifier = Modifier.padding(top = 10.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = {
                haptics.confirm()
                onJustCharged()
            }) {
                Icon(JuiceIcons.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Just charged")
            }
            Spacer(Modifier.width(12.dp))
            if (info.remindAt != null && info.lastChargedAt != null) {
                Text(
                    text = "Reminder ${Format.day(info.remindAt)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textMuted
                )
            }
        }
    }
}

fun reminderSummary(info: ReminderInfo): String {
    val usually = "usually lasts ~${Format.days(info.typicalDays)}"
    val since = info.daysSinceCharge ?: return "Tap “Just charged” when you take it off the charger · $usually"
    val days = since.toInt()
    val charged = when (days) {
        0 -> "Charged today"
        1 -> "Charged 1 day ago"
        else -> "Charged $days days ago"
    }
    return "$charged · $usually"
}

/** Placeholder card shown while the first readings load. */
@Composable
fun SkeletonCard(modifier: Modifier = Modifier) {
    val c = Juice.colors
    val transition = rememberInfiniteTransition(label = "skeleton")
    val a by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "skeletonAlpha"
    )
    JuiceCard(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .alpha(a)
                    .clip(CircleShape)
                    .background(c.surfaceHigh)
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth(0.6f)
                        .height(14.dp)
                        .alpha(a)
                        .clip(CircleShape)
                        .background(c.surfaceHigh)
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.4f)
                        .height(10.dp)
                        .alpha(a)
                        .clip(CircleShape)
                        .background(c.surfaceHigh)
                )
            }
            Box(
                Modifier
                    .size(56.dp)
                    .alpha(a)
                    .clip(CircleShape)
                    .background(c.surfaceHigh)
            )
        }
    }
}
