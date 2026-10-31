package com.juice.battery.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.juice.battery.AppContainer
import com.juice.battery.service.MonitorService
import com.juice.battery.ui.components.BatteryRing
import com.juice.battery.ui.dashboard.DashboardScreen
import com.juice.battery.ui.dashboard.DashboardViewModel
import com.juice.battery.ui.detail.DeviceDetailScreen
import com.juice.battery.ui.detail.DeviceDetailViewModel
import com.juice.battery.ui.diagnostics.DiagnosticsScreen
import com.juice.battery.ui.diagnostics.DiagnosticsViewModel
import com.juice.battery.ui.onboarding.OnboardingScreen
import com.juice.battery.ui.settings.SettingsScreen
import com.juice.battery.ui.settings.SettingsViewModel
import com.juice.battery.ui.theme.Juice
import com.juice.battery.ui.theme.JuiceTheme
import com.juice.battery.ui.theme.isJuiceDark
import com.juice.battery.ui.theme.juiceBackground
import com.juice.battery.data.model.ThemeMode

/** App screens. A tiny back stack keeps navigation simple and dependency-free. */
sealed interface Screen {
    data object Dashboard : Screen
    data class Detail(val key: String) : Screen
    data object Diagnostics : Screen
    data object Settings : Screen

    fun encode(): String = when (this) {
        Dashboard -> "dashboard"
        is Detail -> "detail:$key"
        Diagnostics -> "diagnostics"
        Settings -> "settings"
    }

    companion object {
        fun decode(value: String): Screen = when {
            value.startsWith("detail:") -> Detail(value.removePrefix("detail:"))
            value == "diagnostics" -> Diagnostics
            value == "settings" -> Settings
            else -> Dashboard
        }
    }
}

@Composable
fun JuiceRoot(
    container: AppContainer,
    pendingDeviceKey: String?,
    onPendingDeviceHandled: () -> Unit
) {
    val settings by container.settings.state.collectAsStateWithLifecycle()
    val permissions by container.permissions.collectAsStateWithLifecycle()
    val s = settings
    val dark = isJuiceDark(s?.theme ?: ThemeMode.DARK)

    // Status / navigation bar icon contrast follows the app theme.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    // Keep the background service in line with the settings and permissions.
    val context = LocalContext.current
    LaunchedEffect(s?.onboardingDone, s?.monitoringEnabled, permissions.bluetoothConnect) {
        if (s == null) return@LaunchedEffect
        if (s.onboardingDone && s.monitoringEnabled && permissions.bluetoothConnect) {
            MonitorService.start(context)
        } else if (!s.monitoringEnabled) {
            MonitorService.stop(context)
        }
    }

    JuiceTheme(dark = dark) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .juiceBackground(Juice.colors)
        ) {
            when {
                s == null -> SplashRing()
                !s.onboardingDone -> {
                    val settingsVm: SettingsViewModel = viewModel(
                        factory = viewModelFactory { initializer { SettingsViewModel(container) } }
                    )
                    OnboardingScreen(
                        viewModel = settingsVm,
                        permissions = permissions,
                        onPermissionsChanged = { container.refreshPermissions() }
                    )
                }
                else -> MainNavigation(container, pendingDeviceKey, onPendingDeviceHandled)
            }
        }
    }
}

@Composable
private fun SplashRing() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        BatteryRing(level = null, charging = false, modifier = Modifier.size(120.dp))
    }
}

private val BackStackSaver = listSaver<MutableList<Screen>, String>(
    save = { stack -> stack.map { it.encode() } },
    restore = { saved -> saved.map { Screen.decode(it) }.toMutableStateList() }
)

@Composable
private fun MainNavigation(
    container: AppContainer,
    pendingDeviceKey: String?,
    onPendingDeviceHandled: () -> Unit
) {
    val backStack = rememberSaveable(saver = BackStackSaver) {
        listOf<Screen>(Screen.Dashboard).toMutableStateList()
    }
    var forward by rememberSaveable { mutableStateOf(true) }

    fun navigate(screen: Screen) {
        forward = true
        backStack.add(screen)
    }

    fun back() {
        if (backStack.size > 1) {
            forward = false
            backStack.removeAt(backStack.lastIndex)
        }
    }

    LaunchedEffect(pendingDeviceKey) {
        if (pendingDeviceKey != null) {
            val top = backStack.lastOrNull()
            if (top != Screen.Detail(pendingDeviceKey)) navigate(Screen.Detail(pendingDeviceKey))
            onPendingDeviceHandled()
        }
    }

    BackHandler(enabled = backStack.size > 1) { back() }

    val current = backStack.lastOrNull() ?: Screen.Dashboard
    AnimatedContent(
        targetState = current,
        transitionSpec = {
            val slideSpec = spring<IntOffset>(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
            if (forward) {
                (slideInHorizontally(slideSpec) { it / 3 } + fadeIn()) togetherWith
                    (slideOutHorizontally(slideSpec) { -it / 8 } + fadeOut())
            } else {
                (slideInHorizontally(slideSpec) { -it / 8 } + fadeIn()) togetherWith
                    (slideOutHorizontally(slideSpec) { it / 3 } + fadeOut())
            }
        },
        label = "navigation"
    ) { screen ->
        when (screen) {
            Screen.Dashboard -> {
                val vm: DashboardViewModel = viewModel(
                    factory = viewModelFactory { initializer { DashboardViewModel(container) } }
                )
                DashboardScreen(
                    viewModel = vm,
                    onOpenDevice = { navigate(Screen.Detail(it)) },
                    onOpenSettings = { navigate(Screen.Settings) },
                    onOpenDiagnostics = { navigate(Screen.Diagnostics) },
                    onPermissionsChanged = { container.refreshPermissions() }
                )
            }

            is Screen.Detail -> {
                val vm: DeviceDetailViewModel = viewModel(
                    key = "detail_${screen.key}",
                    factory = viewModelFactory { initializer { DeviceDetailViewModel(container, screen.key) } }
                )
                DeviceDetailScreen(viewModel = vm, onBack = { back() })
            }

            Screen.Diagnostics -> {
                val vm: DiagnosticsViewModel = viewModel(
                    factory = viewModelFactory { initializer { DiagnosticsViewModel(container) } }
                )
                DiagnosticsScreen(
                    viewModel = vm,
                    onBack = { back() },
                    onOpenDevice = { navigate(Screen.Detail(it)) }
                )
            }

            Screen.Settings -> {
                val vm: SettingsViewModel = viewModel(
                    factory = viewModelFactory { initializer { SettingsViewModel(container) } }
                )
                SettingsScreen(
                    viewModel = vm,
                    onBack = { back() },
                    onOpenDiagnostics = { navigate(Screen.Diagnostics) },
                    onPermissionsChanged = { container.refreshPermissions() }
                )
            }
        }
    }
}
