package com.juice.battery.service

import android.util.Log
import com.juice.battery.bluetooth.AdapterState
import com.juice.battery.bluetooth.BluetoothCenter
import com.juice.battery.bluetooth.BtDeviceInfo
import com.juice.battery.bluetooth.GattBatteryReader
import com.juice.battery.bluetooth.PhoneBatteryMonitor
import com.juice.battery.bluetooth.SystemBatteryReader
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.bluetooth.airpods.AirPodsScanner
import com.juice.battery.data.DeviceMerger
import com.juice.battery.data.DeviceRepository
import com.juice.battery.data.ReadingRecorder
import com.juice.battery.data.model.MonitoringMode
import com.juice.battery.data.settings.JuiceSettings
import com.juice.battery.data.settings.SettingsRepository
import com.juice.battery.notifications.Notifier
import com.juice.battery.util.PermissionState
import com.juice.battery.util.Permissions
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The monitoring engine. It runs while anyone holds it: the foreground service
 * (background monitoring) and/or the app's UI while it's on screen.
 */
class BatteryMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    private val bluetooth: BluetoothCenter,
    private val phone: PhoneBatteryMonitor,
    private val systemReader: SystemBatteryReader,
    private val gattReader: GattBatteryReader,
    private val airPods: AirPodsScanner,
    private val repository: DeviceRepository,
    private val recorder: ReadingRecorder,
    private val notifier: Notifier,
    private val permissions: StateFlow<PermissionState>
) {

    private val holders = MutableStateFlow<Set<String>>(emptySet())
    private val uiVisible = MutableStateFlow(false)

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private var engineJob: Job? = null
    private val lock = Any()

    init {
        scope.launch {
            holders.map { it.isNotEmpty() }.distinctUntilChanged().collect { active ->
                if (active) startEngine() else stopEngine()
            }
        }
    }

    fun acquire(tag: String) {
        holders.update { it + tag }
        if (tag == TAG_UI) uiVisible.value = true
        if (tag == TAG_SERVICE) _serviceRunning.value = true
    }

    fun release(tag: String) {
        holders.update { it - tag }
        if (tag == TAG_UI) uiVisible.value = false
        if (tag == TAG_SERVICE) _serviceRunning.value = false
    }

    /** Pull-to-refresh: re-query everything right now. */
    fun refreshNow() {
        scope.launch {
            try {
                phone.refresh()
                bluetooth.refreshNow()
                val connected = bluetooth.connected.value.values
                gattReader.forgetAll()
                systemReader.poll(connected)
                gattReader.sync(connected)
            } catch (e: Exception) {
                Log.w(TAG, "refresh failed", e)
            }
        }
    }

    private fun startEngine() {
        synchronized(lock) {
            if (engineJob?.isActive == true) return
            _running.value = true
            engineJob = scope.launch {
                try {
                    repository.ensurePhoneEntity()
                } catch (e: Exception) {
                    Log.w(TAG, "ensurePhoneEntity failed", e)
                }
                phone.start()
                bluetooth.start()
                systemReader.start()
                gattReader.start()

                // React to connections, settings and UI visibility.
                launch {
                    var hadConnect = Permissions.hasConnect(context)
                    combine(
                        bluetooth.connected,
                        bluetooth.adapterState,
                        settings.state.filterNotNull(),
                        uiVisible,
                        permissions
                    ) { connected, adapterState, s, ui, perms -> EngineInputs(connected, adapterState, s, ui, perms) }
                        .collect { (connected, adapterState, s, ui, perms) ->
                            try {
                                if (perms.bluetoothConnect && !hadConnect) {
                                    // Permission was just granted: open profile proxies and look again.
                                    bluetooth.onPermissionsChanged()
                                }
                                hadConnect = perms.bluetoothConnect
                                val devices = connected.values
                                systemReader.poll(devices)
                                gattReader.sync(devices)
                                recorder.recordPresence(devices)

                                airPods.updateConfig(
                                    AirPodsScanner.Config(
                                        rssiThreshold = s.airPodsRssiThreshold,
                                        modelKey = s.airPodsModel,
                                        myAirPodsConnected = devices.any { it.isAppleAudio }
                                    )
                                )
                                val wantScan = adapterState == AdapterState.ON &&
                                    s.airPodsModel != AirPodsModel.KEY_NONE &&
                                    perms.bluetoothScan &&
                                    (ui || s.monitoringMode == MonitoringMode.ALWAYS || devices.isNotEmpty())
                                airPods.setScanning(wantScan, lowLatency = ui)
                            } catch (e: Exception) {
                                Log.w(TAG, "engine update failed", e)
                            }
                        }
                }

                // Periodic poll (some devices only update their level occasionally).
                launch {
                    while (isActive) {
                        delay(POLL_INTERVAL_MS)
                        try {
                            bluetooth.refreshNow()
                            val devices = bluetooth.connected.value.values
                            systemReader.poll(devices)
                            gattReader.sync(devices)
                        } catch (e: Exception) {
                            Log.w(TAG, "poll failed", e)
                        }
                    }
                }

                // Connection log.
                launch {
                    bluetooth.events.collect { e ->
                        try {
                            repository.onConnectionChange(e.address, e.name, e.type, e.connected, e.timestamp)
                            if (e.connected) gattReader.forget(e.address)
                        } catch (ex: Exception) {
                            Log.w(TAG, "logging connection failed", ex)
                        }
                    }
                }

                // AirPods case-open popup.
                launch {
                    airPods.caseOpened.collect { state ->
                        try {
                            val s = settings.current()
                            if (s.caseOpenPopup) {
                                val key = repository.currentDevices().firstOrNull { it.airPods != null }?.key
                                notifier.showCaseOpened(state, key ?: DeviceMerger.VIRTUAL_AIRPODS_KEY)
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "case popup failed", e)
                        }
                    }
                }

                // History, alerts and widget.
                launch {
                    combine(repository.allDevices, settings.state.filterNotNull()) { list, s -> list to s }
                        .collect { (list, s) ->
                            if (list.isNotEmpty()) recorder.process(list, s)
                        }
                }
            }
        }
    }

    private fun stopEngine() {
        synchronized(lock) {
            engineJob?.cancel()
            engineJob = null
            _running.value = false
        }
        try {
            airPods.stopNow()
            gattReader.stop()
            systemReader.stop()
            bluetooth.stop()
            phone.stop()
        } catch (e: Exception) {
            Log.w(TAG, "stop failed", e)
        }
    }

    private data class EngineInputs(
        val connected: Map<String, BtDeviceInfo>,
        val adapterState: AdapterState,
        val settings: JuiceSettings,
        val uiVisible: Boolean,
        val permissions: PermissionState
    )

    companion object {
        private const val TAG = "BatteryMonitor"
        const val TAG_UI = "ui"
        const val TAG_SERVICE = "service"
        private const val POLL_INTERVAL_MS = 2 * 60_000L
    }
}
