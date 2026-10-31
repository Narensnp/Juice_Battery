@file:OptIn(ExperimentalMaterial3Api::class)

package com.juice.battery.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.ReminderInfo
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.ReminderMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.ui.components.AnimatedNumber
import com.juice.battery.ui.components.BatteryGlyph
import com.juice.battery.ui.components.BatteryRing
import com.juice.battery.ui.components.JuiceCard
import com.juice.battery.ui.components.KeyValueRow
import com.juice.battery.ui.components.Pill
import com.juice.battery.ui.components.RingStyle
import com.juice.battery.ui.components.SectionHeader
import com.juice.battery.ui.components.SourceChip
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.dashboard.reminderSummary
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Format
import kotlin.math.roundToInt

@Composable
fun DeviceDetailScreen(viewModel: DeviceDetailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = Juice.colors
    val device = state.device

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = device?.name ?: "Device",
                        style = MaterialTheme.typography.titleLarge,
                        color = c.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(JuiceIcons.ArrowBack, contentDescription = "Back", tint = c.text)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
        if (device == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (state.loading) "Loading…" else "This device isn't known any more.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.textMuted
                )
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero") { DetailHero(device, state.tempUnit) }

            if (device.status != DeviceStatus.REMINDER) {
                item(key = "remaining") { RemainingCard(device, state.hoursRemaining) }
            }

            item(key = "chart") {
                ChartCard(
                    device = device,
                    readings = state.readings,
                    range = state.range,
                    start = state.rangeStart,
                    end = state.rangeEnd,
                    onRange = viewModel::setRange
                )
            }

            val reminder = device.reminder
            if (reminder != null || device.status == DeviceStatus.NO_BATTERY_SHARED || device.isFit3) {
                item(key = "reminder") {
                    ReminderSection(
                        device = device,
                        info = reminder,
                        onJustCharged = viewModel::justCharged,
                        onUndo = viewModel::undoLastCharge,
                        onMode = viewModel::setReminderMode
                    )
                }
            }

            if (!device.isPhone) {
                item(key = "connections_header") { SectionHeader("Connection history") }
                item(key = "connections") {
                    JuiceCard(modifier = Modifier.fillMaxWidth()) {
                        if (state.events.isEmpty()) {
                            Text(
                                "No connections logged yet.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = c.textMuted
                            )
                        } else {
                            state.events.take(15).forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(color = c.outline.copy(alpha = 0.4f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (e.connected) JuiceIcons.BluetoothConnected else JuiceIcons.LinkOff,
                                        contentDescription = null,
                                        tint = if (e.connected) c.green else c.textMuted,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = if (e.connected) "Connected" else "Disconnected",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = c.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = Format.dayTime(e.timestamp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = c.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "settings_header") { SectionHeader("Device settings") }
            item(key = "settings") {
                DeviceSettingsCard(
                    device = device,
                    defaultThreshold = state.defaultThreshold,
                    canForget = viewModel.canForget,
                    onRename = viewModel::rename,
                    onThreshold = viewModel::setThreshold,
                    onHidden = viewModel::setHidden,
                    onForget = { viewModel.forget(onBack) }
                )
            }
        }
    }
}

@Composable
private fun DetailHero(d: UnifiedDevice, tempUnit: TempUnit) {
    val c = Juice.colors
    val ap = d.airPods
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (ap != null) {
            AirPodsHero(ap)
        } else if (d.status == DeviceStatus.REMINDER && d.reminder != null) {
            val info = d.reminder
            BatteryRing(
                level = null,
                charging = false,
                style = RingStyle.REMINDER,
                reminderFraction = info.usedFraction ?: 0f,
                reminderSegments = info.typicalDays.roundToInt().coerceIn(3, 30),
                stroke = 14.dp,
                description = reminderSummary(info),
                modifier = Modifier.size(210.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = info.daysSinceCharge?.toInt()?.toString() ?: "—",
                        style = MaterialTheme.typography.displayLarge,
                        color = c.violet
                    )
                    Text("days since charge", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                }
            }
        } else {
            val level = d.level
            BatteryRing(
                level = level,
                charging = d.charging,
                stroke = 14.dp,
                description = "${d.name}: " + (level?.let { "$it percent" } ?: "battery unknown") +
                    if (d.charging) ", charging" else "",
                modifier = Modifier.size(210.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (level != null) {
                        AnimatedNumber(value = level, style = MaterialTheme.typography.displayLarge, color = c.text)
                    } else {
                        Text("—", style = MaterialTheme.typography.displayLarge, color = c.textMuted)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BatteryGlyph(level = level, charging = d.charging, size = 15.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = when {
                                d.charging -> d.plugType?.let { "Charging · $it" } ?: "Charging"
                                d.full -> "Full"
                                else -> "On battery"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (d.charging) c.cyan else c.textMuted
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SourceChip(d.source)
            when {
                d.isPhone -> d.temperatureC?.let { Pill(Format.temperature(it, tempUnit), c.amber) }
                d.connected -> Pill("Connected", c.green)
                d.airPodsNearby -> Pill("Nearby", c.cyan)
                else -> Pill("Last seen ${Format.ago(d.lastSeen)}", c.textMuted)
            }
            if (d.updatedAt != null && !d.isPhone) {
                Text(
                    text = "Updated ${Format.ago(d.updatedAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textMuted
                )
            }
        }
    }
}

private val UnifiedDevice.full: Boolean get() = level == 100

@Composable
private fun AirPodsHero(ap: AirPodsState) {
    val c = Juice.colors
    if (ap.single) {
        BatteryRing(level = ap.left.level, charging = ap.left.charging, stroke = 14.dp, modifier = Modifier.size(200.dp)) {
            Icon(JuiceIcons.Headphones, contentDescription = null, tint = c.forLevel(ap.left.level), modifier = Modifier.size(48.dp))
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        HeroPod("Left", ap.left.level, ap.left.charging, ap.left.inEar, JuiceIcons.Pod, 104)
        HeroPod("Case", ap.case.level, ap.case.charging, null, JuiceIcons.Case, 120)
        HeroPod("Right", ap.right.level, ap.right.charging, ap.right.inEar, JuiceIcons.Pod, 104)
    }
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Case updated ${Format.ago(ap.case.updatedAt)} · values in 10% steps",
        style = MaterialTheme.typography.labelSmall,
        color = c.textMuted
    )
}

@Composable
private fun HeroPod(
    label: String,
    level: Int?,
    charging: Boolean,
    inEar: Boolean?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    sizeDp: Int
) {
    val c = Juice.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BatteryRing(
            level = level,
            charging = charging,
            stroke = 8.dp,
            description = "$label: " + (level?.let { "$it percent" } ?: "unknown"),
            modifier = Modifier.size(sizeDp.dp)
        ) {
            Icon(icon, contentDescription = null, tint = c.forLevel(level), modifier = Modifier.size((sizeDp * 0.32f).dp))
        }
        if (level != null) {
            AnimatedNumber(value = level, style = MaterialTheme.typography.titleLarge, color = c.text)
        } else {
            Text("—", style = MaterialTheme.typography.titleLarge, color = c.textMuted)
        }
        Text(
            text = when {
                charging -> "$label · charging"
                inEar == true -> "$label · in ear"
                else -> label
            },
            style = MaterialTheme.typography.labelSmall,
            color = when {
                charging -> c.cyan
                inEar == true -> c.green
                else -> c.textMuted
            }
        )
    }
}

@Composable
private fun RemainingCard(d: UnifiedDevice, hours: Double?) {
    val c = Juice.colors
    JuiceCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(JuiceIcons.Schedule, contentDescription = null, tint = c.lime, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Estimated time remaining", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                Text(
                    text = when {
                        d.charging -> "Charging"
                        d.level == null -> "Unknown"
                        hours != null -> "About ${Format.duration(hours)}"
                        else -> "Not enough data yet"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = c.text
                )
                if (!d.charging && hours == null && d.level != null) {
                    Text(
                        "Juice needs a few readings over at least 20 minutes to learn the drain rate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                } else if (hours != null) {
                    Text(
                        "Based on the recent drain rate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartCard(
    device: UnifiedDevice,
    readings: List<ReadingEntity>,
    range: HistoryRange,
    start: Long,
    end: Long,
    onRange: (HistoryRange) -> Unit
) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    val series = remember(readings, device.isAirPods, c) {
        fun pointsFor(component: String) = readings
            .filter { it.component == component }
            .map { ChartPoint(it.timestamp, it.level, it.charging) }
        if (device.isAirPods) {
            listOf(
                ChartSeries("L", c.green, pointsFor(ReadingEntity.LEFT), fill = false),
                ChartSeries("R", c.cyan, pointsFor(ReadingEntity.RIGHT), fill = false),
                ChartSeries("Case", c.violet, pointsFor(ReadingEntity.CASE), fill = false)
            ).filter { it.points.isNotEmpty() }.ifEmpty {
                listOf(ChartSeries("Battery", c.green, pointsFor(ReadingEntity.MAIN), fill = true))
            }
        } else {
            listOf(ChartSeries("Battery", c.forLevel(device.level), pointsFor(ReadingEntity.MAIN), fill = true))
        }
    }
    JuiceCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Battery history",
                style = MaterialTheme.typography.titleMedium,
                color = c.text,
                modifier = Modifier.weight(1f)
            )
            SingleChoiceSegmentedButtonRow {
                HistoryRange.entries.forEachIndexed { index, r ->
                    SegmentedButton(
                        selected = r == range,
                        onClick = {
                            haptics.tick()
                            onRange(r)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = HistoryRange.entries.size),
                        icon = {}
                    ) {
                        Text(r.label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        HistoryChart(series = series, start = start, end = end, weekView = range == HistoryRange.WEEK)
        if (series.size > 1) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                series.forEach { s -> Pill(s.label, s.color) }
            }
        }
    }
}

@Composable
private fun ReminderSection(
    device: UnifiedDevice,
    info: ReminderInfo?,
    onJustCharged: () -> Unit,
    onUndo: () -> Unit,
    onMode: (ReminderMode) -> Unit
) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    JuiceCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(JuiceIcons.AddAlert, contentDescription = null, tint = c.violet, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text("Charge reminders", style = MaterialTheme.typography.titleMedium, color = c.text)
        }
        Spacer(Modifier.height(8.dp))
        if (device.noSourceWorks || device.status == DeviceStatus.NO_BATTERY_SHARED) {
            Text(
                "This device doesn't share its battery with other apps. Tap “Just charged” when you take it off the charger and Juice will remind you a day before it's likely to run out.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted
            )
            Spacer(Modifier.height(8.dp))
        }
        if (info != null) {
            Text(reminderSummary(info), style = MaterialTheme.typography.bodyMedium, color = c.text)
            KeyValueRow("Learned from your history", if (info.learned) "Yes (${info.chargeCount} charges)" else "Not yet — using your default")
            info.lastChargedAt?.let { KeyValueRow("Last charged", Format.dayTime(it)) }
            info.remindAt?.let { KeyValueRow("Next reminder", Format.dayTime(it)) }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(onClick = {
                haptics.confirm()
                onJustCharged()
            }) {
                Icon(JuiceIcons.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Just charged")
            }
            Spacer(Modifier.width(8.dp))
            if (info?.lastChargedAt != null) {
                TextButton(onClick = onUndo) { Text("Undo last") }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Reminders for this device", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
        Spacer(Modifier.height(6.dp))
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            ReminderMode.entries.forEachIndexed { index, mode ->
                SegmentedButton(
                    selected = device.reminderMode == mode,
                    onClick = {
                        haptics.tick()
                        onMode(mode)
                    },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = ReminderMode.entries.size)
                ) {
                    Text(mode.label)
                }
            }
        }
    }
}

@Composable
private fun DeviceSettingsCard(
    device: UnifiedDevice,
    defaultThreshold: Int,
    canForget: Boolean,
    onRename: (String) -> Unit,
    onThreshold: (Int?) -> Unit,
    onHidden: (Boolean) -> Unit,
    onForget: () -> Unit
) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    var name by rememberSaveable(device.key) { mutableStateOf(if (device.name != device.originalName) device.name else "") }
    var threshold by remember(device.key) { mutableFloatStateOf(device.alertThreshold.toFloat()) }
    LaunchedEffect(device.alertThreshold) { threshold = device.alertThreshold.toFloat() }
    var confirmForget by remember { mutableStateOf(false) }

    JuiceCard(modifier = Modifier.fillMaxWidth()) {
        Text("Custom name", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                placeholder = { Text(device.originalName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = {
                haptics.confirm()
                onRename(name)
            }) { Text("Save") }
        }

        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Low battery alert",
                style = MaterialTheme.typography.bodyLarge,
                color = c.text,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${threshold.roundToInt()}%" + if (!device.customThreshold) " (default)" else "",
                style = MaterialTheme.typography.labelLarge,
                color = c.forLevel(threshold.roundToInt())
            )
        }
        Slider(
            value = threshold,
            onValueChange = {
                if (it.roundToInt() != threshold.roundToInt()) haptics.tick()
                threshold = it
            },
            onValueChangeFinished = { onThreshold(threshold.roundToInt()) },
            valueRange = 5f..50f,
            steps = 8
        )
        if (device.customThreshold) {
            TextButton(onClick = {
                onThreshold(null)
                threshold = defaultThreshold.toFloat()
            }) { Text("Use default ($defaultThreshold%)") }
        }

        if (!device.isPhone) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hide from dashboard", style = MaterialTheme.typography.bodyLarge, color = c.text)
                    Text(
                        "Hidden devices are still monitored and listed in Diagnostics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
                Switch(
                    checked = device.hidden,
                    onCheckedChange = {
                        haptics.toggle(it)
                        onHidden(it)
                    }
                )
            }
        }

        if (canForget) {
            Spacer(Modifier.height(12.dp))
            if (!confirmForget) {
                OutlinedButton(onClick = { confirmForget = true }) {
                    Icon(JuiceIcons.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Forget this device")
                }
            } else {
                Text(
                    "Forget ${device.name}? Its settings are removed; history stays for 30 days.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.text
                )
                Row {
                    TextButton(onClick = { confirmForget = false }) { Text("Cancel") }
                    TextButton(onClick = {
                        haptics.confirm()
                        onForget()
                    }) { Text("Forget", color = c.red) }
                }
            }
        }
    }
}
