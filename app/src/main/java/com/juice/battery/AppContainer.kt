package com.juice.battery

import android.content.Context
import com.juice.battery.bluetooth.BluetoothCenter
import com.juice.battery.bluetooth.GattBatteryReader
import com.juice.battery.bluetooth.PhoneBatteryMonitor
import com.juice.battery.bluetooth.SystemBatteryReader
import com.juice.battery.bluetooth.airpods.AirPodsScanner
import com.juice.battery.data.DeviceRepository
import com.juice.battery.data.DiagnosticsStore
import com.juice.battery.data.ReadingRecorder
import com.juice.battery.data.db.JuiceDatabase
import com.juice.battery.data.settings.SettingsRepository
import com.juice.battery.notifications.Notifier
import com.juice.battery.service.BatteryMonitor
import com.juice.battery.util.PermissionState
import com.juice.battery.util.Permissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Manual dependency injection: one instance of everything, created by [JuiceApp]. */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: JuiceDatabase by lazy { JuiceDatabase.build(appContext) }

    val settings = SettingsRepository(appContext, appScope)

    val diagnostics = DiagnosticsStore()

    val notifier = Notifier(appContext)

    val bluetooth = BluetoothCenter(appContext, appScope, diagnostics)

    val phoneBattery = PhoneBatteryMonitor(appContext)

    val systemReader = SystemBatteryReader(appContext, diagnostics)

    val gattReader = GattBatteryReader(appContext, appScope, diagnostics)

    val airPodsScanner = AirPodsScanner(appContext, appScope, diagnostics)

    val repository: DeviceRepository by lazy {
        DeviceRepository(
            context = appContext,
            scope = appScope,
            db = database,
            settings = settings,
            bluetooth = bluetooth,
            phoneMonitor = phoneBattery,
            systemReader = systemReader,
            gattReader = gattReader,
            airPodsScanner = airPodsScanner,
            diagnostics = diagnostics
        )
    }

    private val recorder: ReadingRecorder by lazy {
        ReadingRecorder(appContext, appScope, database, repository, notifier)
    }

    val monitor: BatteryMonitor by lazy {
        BatteryMonitor(
            context = appContext,
            scope = appScope,
            settings = settings,
            bluetooth = bluetooth,
            phone = phoneBattery,
            systemReader = systemReader,
            gattReader = gattReader,
            airPods = airPodsScanner,
            repository = repository,
            recorder = recorder,
            notifier = notifier,
            permissions = permissions
        )
    }

    private val _permissions = MutableStateFlow(Permissions.snapshot(appContext))
    val permissions: StateFlow<PermissionState> = _permissions.asStateFlow()

    fun refreshPermissions() {
        _permissions.value = Permissions.snapshot(appContext)
    }
}
