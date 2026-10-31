@file:OptIn(ExperimentalMaterial3Api::class)

package com.juice.battery.ui.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juice.battery.bluetooth.AdapterState
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.data.AttemptResult
import com.juice.battery.data.SourceAttempt
import com.juice.battery.ui.components.DeviceIconBadge
import com.juice.battery.ui.components.JuiceCard
import com.juice.battery.ui.components.KeyValueRow
import com.juice.battery.ui.components.Pill
import com.juice.battery.ui.components.SectionHeader
import com.juice.battery.ui.components.SourceChip
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.ui.theme.JuiceColors
import com.juice.battery.util.Format

@Composable
fun DiagnosticsScreen(
    viewModel: DiagnosticsViewModel,
    onBack: () -> Unit,
    onOpenDevice: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = Juice.colors
    val haptics = rememberHaptics()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics", style = MaterialTheme.typography.titleLarge, color = c.text) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(JuiceIcons.ArrowBack, contentDescription = "Back", tint = c.text)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        haptics.tick()
                        viewModel.refresh()
                    }) {
                        Icon(JuiceIcons.Refresh, contentDescription = "Check again", tint = c.textMuted)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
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
            // Galaxy Fit3 verdict first: the main question this screen answers.
            val fit3 = state.devices.firstOrNull { it.isFit3 }
            if (fit3 != null) {
                item(key = "fit3") {
                    JuiceCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            DeviceIconBadge(type = fit3.type, tint = c.violet)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Does my ${fit3.name} share its battery?", style = MaterialTheme.typography.titleMedium, color = c.text)
                                Text(
                                    text = fit3.verdict,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = verdictColor(fit3.verdictPositive, c)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        fit3.attempts.forEach { AttemptRow(it) }
                        if (fit3.verdictPositive == false) {
                            Text(
                                "Juice will track it with charge reminders instead: tap “Just charged” on its card when you take it off the charger.",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.textMuted,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }

            item(key = "system_header") { SectionHeader("System") }
            item(key = "system") {
                val p = state.permissions
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    KeyValueRow(
                        "Bluetooth",
                        when (state.adapterState) {
                            AdapterState.ON -> "On"
                            AdapterState.OFF -> "Off"
                            AdapterState.TURNING_ON -> "Turning on"
                            AdapterState.TURNING_OFF -> "Turning off"
                            AdapterState.UNAVAILABLE -> "Not available"
                        },
                        valueColor = if (state.adapterState == AdapterState.ON) c.green else c.amber
                    )
                    PermissionRow("Nearby devices (connect)", p?.bluetoothConnect)
                    PermissionRow("Nearby devices (scan)", p?.bluetoothScan)
                    PermissionRow("Notifications", p?.notifications)
                    PermissionRow("Battery optimization off", p?.ignoringBatteryOptimizations)
                    KeyValueRow(
                        "Background service",
                        if (state.serviceRunning) "Running" else "Stopped",
                        valueColor = if (state.serviceRunning) c.green else c.textMuted
                    )
                    KeyValueRow(
                        "Monitoring engine",
                        if (state.engineRunning) "Active" else "Idle",
                        valueColor = if (state.engineRunning) c.green else c.textMuted
                    )
                    if (state.notes.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        state.notes.forEach { note ->
                            Text(
                                "• ${note.message}",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.amber,
                                modifier = Modifier.padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            item(key = "scan_header") { SectionHeader("AirPods scanning") }
            item(key = "scan") {
                val s = state.scan
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    KeyValueRow("Status", if (s.scanning) "Scanning" else "Not scanning", valueColor = if (s.scanning) c.green else c.textMuted)
                    KeyValueRow("Mode", s.mode)
                    KeyValueRow("Last scan started", s.lastScanStart?.let { "${Format.clock(it)} (${Format.ago(it)})" } ?: "Never")
                    KeyValueRow("Last broadcast heard", s.lastResultAt?.let { Format.ago(it) } ?: "None yet")
                    s.lastModel?.let { KeyValueRow("Last model", it) }
                    s.lastRssi?.let { KeyValueRow("Last signal", "$it dBm (need ≥ ${state.rssiThreshold} dBm)") }
                    KeyValueRow("My AirPods model", AirPodsModel.describeKey(state.airPodsModelSetting))
                    KeyValueRow("Accepted / ignored", "${s.acceptedCount} / ${s.rejectedCount}")
                    s.lastDecision?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = c.textMuted, modifier = Modifier.padding(top = 4.dp))
                    }
                    s.error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = c.red, modifier = Modifier.padding(top = 4.dp))
                    }
                    state.airPods?.let { ap ->
                        HorizontalDivider(color = c.outline.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 8.dp))
                        KeyValueRow("Remembered AirPods", ap.displayName)
                        KeyValueRow(
                            "Left / Right / Case",
                            "${Format.percent(ap.left.level)} / ${Format.percent(ap.right.level)} / ${Format.percent(ap.case.level)}"
                        )
                        KeyValueRow("Case updated", Format.ago(ap.case.updatedAt))
                    }
                }
            }

            item(key = "devices_header") { SectionHeader("Battery sources per device") }
            if (state.devices.isEmpty()) {
                item(key = "devices_empty") {
                    JuiceCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "No Bluetooth devices seen yet. Connect a device and come back.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.textMuted
                        )
                    }
                }
            }
            items(state.devices, key = { "dev_" + it.key }) { row ->
                JuiceCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onOpenDevice(row.key) },
                    onClickLabel = "Open ${row.name}"
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DeviceIconBadge(type = row.type, tint = if (row.connected) c.cyan else c.textMuted, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                row.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(row.transport, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                        }
                        if (row.connected) Pill("Connected", c.green)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        row.verdict,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = verdictColor(row.verdictPositive, c)
                    )
                    Spacer(Modifier.height(4.dp))
                    if (row.attempts.isEmpty()) {
                        Text("No sources tried yet.", style = MaterialTheme.typography.bodySmall, color = c.textMuted)
                    } else {
                        row.attempts.forEach { AttemptRow(it) }
                    }
                }
            }

            item(key = "recent_header") { SectionHeader("Recent readings") }
            item(key = "recent") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    if (state.recent.isEmpty()) {
                        Text("No readings logged yet.", style = MaterialTheme.typography.bodyMedium, color = c.textMuted)
                    } else {
                        state.recent.forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider(color = c.outline.copy(alpha = 0.3f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    Format.clock(r.time),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.textMuted,
                                    modifier = Modifier.width(64.dp)
                                )
                                Text(
                                    r.deviceName + when (r.component) {
                                        "left" -> " · L"
                                        "right" -> " · R"
                                        "case" -> " · Case"
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "${r.level}%" + if (r.charging) " ⚡" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.forLevel(r.level)
                                )
                                Spacer(Modifier.width(8.dp))
                                SourceChip(r.source)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttemptRow(a: SourceAttempt) {
    val c = Juice.colors
    val (icon, tint) = when (a.result) {
        AttemptResult.WORKED -> JuiceIcons.CheckCircle to c.green
        AttemptResult.PENDING -> JuiceIcons.Schedule to c.textMuted
        AttemptResult.SKIPPED -> JuiceIcons.Info to c.textMuted
        AttemptResult.NO_DATA, AttemptResult.NOT_SUPPORTED -> JuiceIcons.Error to c.amber
        AttemptResult.FAILED -> JuiceIcons.Error to c.red
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, contentDescription = a.result.label, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.source.label, style = MaterialTheme.typography.labelLarge, color = c.text)
                Spacer(Modifier.width(6.dp))
                Text(
                    a.result.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tint.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Text(a.detail, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            Text(Format.ago(a.timestamp), style = MaterialTheme.typography.labelSmall, color = c.textMuted.copy(alpha = 0.7f))
        }
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean?) {
    val c = Juice.colors
    KeyValueRow(
        label,
        when (granted) {
            true -> "Granted"
            false -> "Not granted"
            null -> "—"
        },
        valueColor = when (granted) {
            true -> c.green
            false -> c.amber
            null -> c.textMuted
        }
    )
}

private fun verdictColor(positive: Boolean?, c: JuiceColors): Color = when (positive) {
    true -> c.green
    false -> c.amber
    null -> c.textMuted
}
