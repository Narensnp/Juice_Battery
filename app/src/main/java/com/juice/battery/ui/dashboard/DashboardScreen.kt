@file:OptIn(ExperimentalMaterial3Api::class)

package com.juice.battery.ui.dashboard

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juice.battery.bluetooth.AdapterState
import com.juice.battery.ui.components.InfoBanner
import com.juice.battery.ui.components.SectionHeader
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.Permissions

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onOpenDevice: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onPermissionsChanged: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = Juice.colors
    val haptics = rememberHaptics()
    val context = LocalContext.current

    var deniedOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { granted -> !granted }) deniedOnce = true
        onPermissionsChanged()
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(JuiceIcons.Bolt, contentDescription = null, tint = c.lime, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Juice", style = MaterialTheme.typography.headlineMedium, color = c.text)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        haptics.tick()
                        onOpenDiagnostics()
                    }) {
                        Icon(JuiceIcons.Diagnostics, contentDescription = "Diagnostics", tint = c.textMuted)
                    }
                    IconButton(onClick = {
                        haptics.tick()
                        onOpenSettings()
                    }) {
                        Icon(JuiceIcons.Settings, contentDescription = "Settings", tint = c.textMuted)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = {
                haptics.tick()
                viewModel.refresh()
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding())
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = padding.calculateBottomPadding() + 32.dp
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero") {
                    HeroOrbit(
                        phone = state.phone,
                        satellites = state.satellites,
                        tempUnit = state.tempUnit,
                        onOpenDevice = onOpenDevice
                    )
                }

                val permissions = state.permissions
                if (permissions != null && !permissions.bluetoothReady) {
                    item(key = "perm") {
                        InfoBanner(
                            icon = JuiceIcons.Bluetooth,
                            title = "Allow nearby devices",
                            message = "Juice needs Bluetooth access to see your AirPods, band and other devices. It never uses your location.",
                            tint = c.cyan,
                            actionLabel = if (deniedOnce) "Open app settings" else "Allow",
                            onAction = {
                                if (deniedOnce) {
                                    try {
                                        context.startActivity(
                                            appSettingsIntent(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (e: Exception) {
                                        permissionLauncher.launch(Permissions.bluetoothPermissions())
                                    }
                                } else {
                                    permissionLauncher.launch(Permissions.bluetoothPermissions())
                                }
                            }
                        )
                    }
                }

                when (state.adapterState) {
                    AdapterState.OFF, AdapterState.TURNING_OFF -> item(key = "bt_off") {
                        InfoBanner(
                            icon = JuiceIcons.BluetoothOff,
                            title = "Bluetooth is off",
                            message = "Turn Bluetooth on to see your devices' batteries. This phone's battery is still shown above.",
                            tint = c.amber,
                            actionLabel = "Open Bluetooth settings",
                            onAction = {
                                try {
                                    context.startActivity(
                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (e: Exception) {
                                    // No settings screen available.
                                }
                            }
                        )
                    }

                    AdapterState.UNAVAILABLE -> item(key = "bt_none") {
                        InfoBanner(
                            icon = JuiceIcons.BluetoothOff,
                            title = "No Bluetooth",
                            message = "This device doesn't have Bluetooth, so only its own battery can be shown.",
                            tint = c.red
                        )
                    }

                    else -> Unit
                }

                if (!state.monitoringEnabled) {
                    item(key = "paused") {
                        InfoBanner(
                            icon = JuiceIcons.Info,
                            title = "Background monitoring is off",
                            message = "Juice only updates while it's open. Turn monitoring on in Settings for alerts and the widget.",
                            tint = c.textMuted,
                            actionLabel = "Settings",
                            onAction = onOpenSettings
                        )
                    }
                }

                item(key = "header") {
                    SectionHeader(text = "Devices")
                }

                if (state.loading) {
                    items(3, key = { "skeleton$it" }) { SkeletonCard() }
                } else {
                    items(state.devices, key = { it.key }) { device ->
                        DeviceCard(
                            device = device,
                            tempUnit = state.tempUnit,
                            onOpen = {
                                haptics.tick()
                                onOpenDevice(device.key)
                            },
                            onJustCharged = { viewModel.justCharged(device.key) },
                            onUseReminders = {
                                haptics.tick()
                                viewModel.useChargeReminders(device.key)
                            },
                            modifier = Modifier.animateItem()
                        )
                    }
                    if (state.others.isEmpty() && state.adapterState == AdapterState.ON) {
                        item(key = "empty") { EmptyDevices() }
                    }
                }

                item(key = "footer") {
                    Text(
                        text = "Pull down to refresh",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.textMuted.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyDevices() {
    val c = Juice.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(JuiceIcons.Devices, contentDescription = null, tint = c.textMuted, modifier = Modifier.size(40.dp))
            Text(
                "No devices connected",
                style = MaterialTheme.typography.titleMedium,
                color = c.text,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "Connect your AirPods, Galaxy Fit3 or another Bluetooth device and it shows up here. Opening your AirPods case nearby works too.",
                style = MaterialTheme.typography.bodyMedium,
                color = c.textMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}

private fun appSettingsIntent(packageName: String): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
