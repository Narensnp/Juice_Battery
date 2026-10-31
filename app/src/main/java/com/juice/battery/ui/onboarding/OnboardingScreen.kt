package com.juice.battery.ui.onboarding

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.ui.components.BatteryRing
import com.juice.battery.ui.components.JuiceCard
import com.juice.battery.ui.components.rememberHaptics
import com.juice.battery.ui.icons.JuiceIcons
import com.juice.battery.ui.settings.SettingsViewModel
import com.juice.battery.ui.settings.requestIgnoreBatteryOptimizations
import com.juice.battery.ui.theme.Juice
import com.juice.battery.util.PermissionState
import com.juice.battery.util.Permissions

private enum class Step { WELCOME, BLUETOOTH, NOTIFICATIONS, BATTERY, AIRPODS }

/** Welcome → Bluetooth → notifications → battery optimization → pick my AirPods. */
@Composable
fun OnboardingScreen(
    viewModel: SettingsViewModel,
    permissions: PermissionState,
    onPermissionsChanged: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val c = Juice.colors
    val haptics = rememberHaptics()
    val context = LocalContext.current
    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var forward by rememberSaveable { mutableStateOf(true) }
    var bluetoothDenied by rememberSaveable { mutableStateOf(false) }
    val steps = Step.entries
    val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]

    fun next() {
        haptics.tick()
        forward = true
        if (stepIndex < steps.lastIndex) stepIndex++
    }

    BackHandler(enabled = stepIndex > 0) {
        forward = false
        stepIndex--
    }

    val bluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        onPermissionsChanged()
        if (result.values.all { it }) next() else bluetoothDenied = true
    }
    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onPermissionsChanged()
        next()
    }

    // Skip the notification step where no runtime permission exists and notifications are on.
    LaunchedEffect(step, permissions.notifications) {
        if (step == Step.NOTIFICATIONS && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && permissions.notifications) {
            next()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        // Progress dots
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            steps.forEachIndexed { i, _ ->
                val active = i == stepIndex
                val width by animateDpAsState(
                    targetValue = if (active) 26.dp else 8.dp,
                    animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
                    label = "dot"
                )
                val color by animateColorAsState(if (i <= stepIndex) c.lime else c.track, label = "dotColor")
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .height(8.dp)
                        .width(width)
                        .clip(CircleShape)
                        .background(color)
                )
            }
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                if (forward) {
                    (slideInHorizontally { it / 2 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut())
                } else {
                    (slideInHorizontally { -it / 2 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
                }
            },
            modifier = Modifier.weight(1f),
            label = "onboarding"
        ) { current ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                when (current) {
                    Step.WELCOME -> StepContent(
                        title = "Welcome to Juice",
                        body = "Every battery around you in one place: this phone, your AirPods (left, right and case), your Galaxy Fit3 and any other Bluetooth device that shares its level.",
                        art = { WelcomeArt() }
                    )

                    Step.BLUETOOTH -> StepContent(
                        title = "Find your devices",
                        body = if (bluetoothDenied) {
                            "Without “Nearby devices” access Juice can only show this phone. You can allow it in Android settings any time."
                        } else {
                            "Juice needs “Nearby devices” access to read battery levels from connected devices and AirPods broadcasts. It never uses your location."
                        },
                        art = { IconArt(JuiceIcons.Bluetooth, c.cyan) }
                    )

                    Step.NOTIFICATIONS -> StepContent(
                        title = "Stay ahead of empty",
                        body = "Allow notifications for low battery alerts, charge reminders and the AirPods case popup. The background notification stays quiet.",
                        art = { IconArt(JuiceIcons.Notifications, c.amber) }
                    )

                    Step.BATTERY -> StepContent(
                        title = "Keep Juice running",
                        body = "Samsung phones pause apps in the background. Excluding Juice from battery optimization keeps alerts and the widget up to date. Juice itself uses very little power.",
                        art = { IconArt(JuiceIcons.BatterySaver, c.green) }
                    )

                    Step.AIRPODS -> AirPodsStep(
                        selected = state.settings?.airPodsModel ?: AirPodsModel.KEY_ANY,
                        onSelect = { viewModel.setAirPodsModel(it) }
                    )
                }
            }
        }

        // Actions
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val primaryColors = ButtonDefaults.buttonColors(containerColor = c.lime, contentColor = Color(0xFF0B1200))
            when (step) {
                Step.WELCOME -> PrimaryButton("Get started", primaryColors) { next() }

                Step.BLUETOOTH -> {
                    if (permissions.bluetoothReady) {
                        PrimaryButton("Continue", primaryColors) { next() }
                    } else if (bluetoothDenied) {
                        PrimaryButton("Open app settings", primaryColors) {
                            try {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (e: Exception) {
                                // ignore
                            }
                        }
                        TextButton(onClick = { next() }) { Text("Continue without", color = c.textMuted) }
                    } else {
                        PrimaryButton("Allow nearby devices", primaryColors) {
                            bluetoothLauncher.launch(Permissions.bluetoothPermissions())
                        }
                        TextButton(onClick = { next() }) { Text("Not now", color = c.textMuted) }
                    }
                }

                Step.NOTIFICATIONS -> {
                    if (permissions.notifications) {
                        PrimaryButton("Continue", primaryColors) { next() }
                    } else {
                        PrimaryButton("Allow notifications", primaryColors) {
                            val perms = Permissions.notificationPermissions()
                            if (perms.isNotEmpty()) notificationLauncher.launch(perms) else next()
                        }
                        TextButton(onClick = { next() }) { Text("Not now", color = c.textMuted) }
                    }
                }

                Step.BATTERY -> {
                    if (permissions.ignoringBatteryOptimizations) {
                        PrimaryButton("Continue", primaryColors) { next() }
                    } else {
                        PrimaryButton("Exclude Juice", primaryColors) { requestIgnoreBatteryOptimizations(context) }
                        TextButton(onClick = { next() }) { Text("Skip", color = c.textMuted) }
                    }
                }

                Step.AIRPODS -> PrimaryButton("Start monitoring", primaryColors) {
                    haptics.confirm()
                    viewModel.finishOnboarding()
                }
            }
        }
    }
}

@Composable
private fun PrimaryButton(text: String, colors: androidx.compose.material3.ButtonColors, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = colors,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StepContent(title: String, body: String, art: @Composable () -> Unit) {
    val c = Juice.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        art()
        Spacer(Modifier.height(32.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = c.text,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = c.textMuted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WelcomeArt() {
    val c = Juice.colors
    Box(contentAlignment = Alignment.Center) {
        BatteryRing(level = 82, charging = true, stroke = 14.dp, modifier = Modifier.size(220.dp)) {
            Icon(JuiceIcons.Bolt, contentDescription = null, tint = c.lime, modifier = Modifier.size(72.dp))
        }
    }
}

@Composable
private fun IconArt(icon: ImageVector, tint: Color) {
    BatteryRing(level = 100, charging = false, stroke = 10.dp, colorOverride = tint, modifier = Modifier.size(180.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(64.dp))
    }
}

@Composable
private fun AirPodsStep(selected: String, onSelect: (String) -> Unit) {
    val c = Juice.colors
    val haptics = rememberHaptics()
    val options: List<Pair<String, String>> = buildList {
        add(AirPodsModel.KEY_ANY to "Any model (recommended)")
        AirPodsModel.selectable().forEach { add(it.name to it.displayName) }
        add(AirPodsModel.KEY_NONE to "I don't have AirPods")
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconArt(JuiceIcons.Earbuds, c.violet)
        Spacer(Modifier.height(20.dp))
        Text("Which AirPods are yours?", style = MaterialTheme.typography.headlineMedium, color = c.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Picking your model helps Juice ignore other people's AirPods nearby.",
            style = MaterialTheme.typography.bodyMedium,
            color = c.textMuted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        JuiceCard(modifier = Modifier.fillMaxWidth(), contentPadding = 8.dp) {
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
                            }
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = key == selected, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.bodyLarge, color = c.text)
                }
            }
        }
    }
}
