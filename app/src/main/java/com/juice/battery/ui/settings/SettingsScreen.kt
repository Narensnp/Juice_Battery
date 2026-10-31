@file:OptIn(ExperimentalMaterial3Api::class)

package com.juice.battery.ui.settings

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.data.model.MonitoringMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.data.model.ThemeMode
import com.juice.battery.ui.components.JuiceCard
import com.juice.battery.ui.components.KeyValueRow
import com.juice.battery.ui.components.SectionHeader
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Permissions
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onPermissionsChanged: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = Juice.colors
    val context = LocalContext.current
    val s = state.settings
    val p = state.permissions

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { onPermissionsChanged() }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge, color = c.text) },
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
        if (s == null) return@Scaffold
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "monitoring_header") { SectionHeader("Monitoring") }
            item(key = "monitoring") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    SwitchRow(
                        title = "Background monitoring",
                        subtitle = if (state.serviceRunning) "Running with a quiet notification" else "Juice only updates while open",
                        checked = s.monitoringEnabled,
                        onChange = { viewModel.setMonitoringEnabled(it) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Scan for AirPods", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = MonitoringMode.entries,
                        selected = s.monitoringMode,
                        label = { if (it == MonitoringMode.ALWAYS) "Always" else "When connected" },
                        onSelect = { viewModel.setMonitoringMode(it) }
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (s.monitoringMode == MonitoringMode.ALWAYS) {
                            "Low-power scanning all the time, so the case-open popup works even before your AirPods connect."
                        } else {
                            "Battery-friendly: scans only while a Bluetooth device is connected to this phone."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }

            item(key = "alerts_header") { SectionHeader("Alerts") }
            item(key = "alerts") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    SwitchRow(
                        title = "Low battery alerts",
                        subtitle = "Once per discharge, never repeated",
                        checked = s.lowAlertsEnabled,
                        onChange = { viewModel.setLowAlertsEnabled(it) }
                    )
                    SliderRow(
                        title = "Default alert level",
                        value = s.defaultLowThreshold,
                        range = 5..50,
                        step = 5,
                        format = { "$it%" },
                        onChange = { viewModel.setDefaultLowThreshold(it) }
                    )
                    SwitchRow(
                        title = "Fully charged alert",
                        subtitle = "Tell me when a device reaches 100% while charging",
                        checked = s.fullChargeAlert,
                        onChange = { viewModel.setFullChargeAlert(it) }
                    )
                    if (p != null && !p.notifications) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = {
                            val perms = Permissions.notificationPermissions()
                            if (perms.isNotEmpty()) notificationLauncher.launch(perms) else openNotificationSettings(context)
                        }) {
                            Icon(JuiceIcons.Notifications, contentDescription = null, tint = c.amber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Notifications are off — turn them on", color = c.amber)
                        }
                    }
                }
            }

            item(key = "airpods_header") { SectionHeader("AirPods") }
            item(key = "airpods") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    AirPodsModelPicker(
                        selected = s.airPodsModel,
                        onSelect = { viewModel.setAirPodsModel(it) }
                    )
                    SliderRow(
                        title = "Signal threshold",
                        value = s.airPodsRssiThreshold,
                        range = -90..-40,
                        step = 5,
                        format = { "$it dBm" },
                        onChange = { viewModel.setRssiThreshold(it) }
                    )
                    Text(
                        "Only broadcasts stronger than this are accepted, so other people's AirPods nearby are ignored. Higher (e.g. −55) = stricter. A looser limit is used while your AirPods are connected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = "Case-open popup",
                        subtitle = "Show left, right and case battery when you open the case near your phone",
                        checked = s.caseOpenPopup,
                        onChange = { viewModel.setCaseOpenPopup(it) }
                    )
                }
            }

            item(key = "reminders_header") { SectionHeader("Charge reminders") }
            item(key = "reminders") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    SwitchRow(
                        title = "Charge reminders",
                        subtitle = "For devices that don't share their battery, like a Galaxy Fit3",
                        checked = s.remindersEnabled,
                        onChange = { viewModel.setRemindersEnabled(it) }
                    )
                    SliderRow(
                        title = "Default days between charges",
                        value = s.defaultChargeDays,
                        range = 1..30,
                        step = 1,
                        format = { if (it == 1) "1 day" else "$it days" },
                        onChange = { viewModel.setDefaultChargeDays(it) }
                    )
                    Text(
                        "Used until Juice learns your own rhythm from your “Just charged” taps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                }
            }

            item(key = "appearance_header") { SectionHeader("Appearance") }
            item(key = "appearance") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Theme", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = ThemeMode.entries,
                        selected = s.theme,
                        label = { it.label },
                        onSelect = { viewModel.setTheme(it) }
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("Temperature unit", style = MaterialTheme.typography.labelMedium, color = c.textMuted)
                    Spacer(Modifier.height(6.dp))
                    Segmented(
                        options = TempUnit.entries,
                        selected = s.tempUnit,
                        label = { it.label },
                        onSelect = { viewModel.setTempUnit(it) }
                    )
                }
            }

            item(key = "battery_header") { SectionHeader("Battery optimization") }
            item(key = "battery") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    val ignoring = p?.ignoringBatteryOptimizations == true
                    KeyValueRow(
                        "Juice is excluded",
                        if (ignoring) "Yes" else "No",
                        valueColor = if (ignoring) c.green else c.amber
                    )
                    Text(
                        "Samsung may pause background apps. Excluding Juice keeps alerts, the widget and the case popup reliable. Its own battery use stays tiny.",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textMuted
                    )
                    if (!ignoring) {
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(onClick = {
                            requestIgnoreBatteryOptimizations(context)
                        }) {
                            Icon(JuiceIcons.BatterySaver, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Exclude Juice")
                        }
                    }
                }
            }

            item(key = "about_header") { SectionHeader("About") }
            item(key = "about") {
                JuiceCard(modifier = Modifier.fillMaxWidth()) {
                    KeyValueRow("Version", appVersion(context))
                    TextButton(onClick = onOpenDiagnostics) {
                        Icon(JuiceIcons.Diagnostics, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Diagnostics")
                    }
                    TextButton(onClick = { viewModel.restartOnboarding() }) {
                        Icon(JuiceIcons.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run setup again")
                    }
                }
            }
        }
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) {
                haptics.toggle(!checked)
                onChange(!checked)
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textMuted)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = {
                haptics.toggle(it)
                onChange(it)
            }
        )
    }
}

@Composable
fun SliderRow(
    title: String,
    value: Int,
    range: IntRange,
    step: Int,
    format: (Int) -> String,
    onChange: (Int) -> Unit
) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    var local by remember { mutableFloatStateOf(value.toFloat()) }
    LaunchedEffect(value) { local = value.toFloat() }
    val steps = ((range.last - range.first) / step - 1).coerceAtLeast(0)
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = c.text, modifier = Modifier.weight(1f))
            Text(format(local.roundToInt()), style = MaterialTheme.typography.labelLarge, color = c.lime)
        }
        Slider(
            value = local,
            onValueChange = {
                if (it.roundToInt() != local.roundToInt()) haptics.tick()
                local = it
            },
            onValueChangeFinished = { onChange(local.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = steps
        )
    }
}

@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    val haptics = rememberHaptics()
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = {
                    haptics.tick()
                    onSelect(option)
                },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
            ) {
                Text(label(option), maxLines = 1)
            }
        }
    }
}

@Composable
fun AirPodsModelPicker(selected: String, onSelect: (String) -> Unit) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val options: List<Pair<String, String>> = buildList {
        add(AirPodsModel.KEY_ANY to "Any model")
        AirPodsModel.selectable().forEach { add(it.name to it.displayName) }
        add(AirPodsModel.KEY_NONE to "I don't have AirPods")
    }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    haptics.tick()
                    expanded = !expanded
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("My AirPods", style = MaterialTheme.typography.bodyLarge, color = c.text)
                Text(AirPodsModel.describeKey(selected), style = MaterialTheme.typography.bodySmall, color = c.lime)
            }
            Icon(
                imageVector = JuiceIcons.ChevronRight,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = c.textMuted
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column {
                options.forEach { (key, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = key == selected,
                                role = Role.RadioButton,
                                onClick = {
                                    haptics.tick()
                                    onSelect(key)
                                    expanded = false
                                }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = key == selected, onClick = null)
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = c.text)
                    }
                }
            }
        }
    }
}

@SuppressLint("BatteryLife")
fun requestIgnoreBatteryOptimizations(context: Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(direct)
    } catch (e: Exception) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e2: Exception) {
            // Nothing else we can open.
        }
    }
}

fun openNotificationSettings(context: Context) {
    try {
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (e: Exception) {
        // ignore
    }
}

@Suppress("DEPRECATION")
private fun appVersion(context: Context): String = try {
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
    } else {
        context.packageManager.getPackageInfo(context.packageName, 0)
    }
    info.versionName ?: "1.0"
} catch (e: Exception) {
    "1.0"
}
