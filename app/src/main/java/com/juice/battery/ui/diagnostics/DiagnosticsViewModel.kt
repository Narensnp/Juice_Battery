package com.juice.battery.ui.diagnostics

import android.bluetooth.BluetoothDevice
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.juice.battery.AppContainer
import com.juice.battery.bluetooth.AdapterState
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.AttemptResult
import com.juice.battery.data.DeviceDiagnostics
import com.juice.battery.data.DiagNote
import com.juice.battery.data.ScanInfo
import com.juice.battery.data.SourceAttempt
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.db.DeviceEntity
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.DeviceType
import com.juice.battery.util.PermissionState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DeviceDiagRow(
    val key: String,
    val name: String,
    val type: DeviceType,
    val connected: Boolean,
    val transport: String,
    val isFit3: Boolean,
    val attempts: List<SourceAttempt>,
    val verdict: String,
    val verdictPositive: Boolean?
)

data class ReadingRow(
    val time: Long,
    val deviceName: String,
    val component: String,
    val level: Int,
    val charging: Boolean,
    val source: BatterySource?
)

data class DiagnosticsUiState(
    val adapterState: AdapterState = AdapterState.ON,
    val permissions: PermissionState? = null,
    val serviceRunning: Boolean = false,
    val engineRunning: Boolean = false,
    val scan: ScanInfo = ScanInfo(),
    val airPods: AirPodsState? = null,
    val airPodsModelSetting: String = AirPodsModel.KEY_ANY,
    val rssiThreshold: Int = -65,
    val notes: List<DiagNote> = emptyList(),
    val devices: List<DeviceDiagRow> = emptyList(),
    val recent: List<ReadingRow> = emptyList()
)

class DiagnosticsViewModel(private val container: AppContainer) : ViewModel() {

    private data class Part1(
        val adapter: AdapterState,
        val permissions: PermissionState,
        val serviceRunning: Boolean,
        val engineRunning: Boolean,
        val scan: ScanInfo
    )

    private data class Part2(
        val airPods: AirPodsState?,
        val notes: List<DiagNote>,
        val diag: Map<String, DeviceDiagnostics>,
        val devices: List<UnifiedDevice>,
        val entities: List<DeviceEntity>
    )

    private val part1 = combine(
        container.bluetooth.adapterState,
        container.permissions,
        container.monitor.serviceRunning,
        container.monitor.running,
        container.diagnostics.scan
    ) { a, p, s, e, scan -> Part1(a, p, s, e, scan) }

    private val part2 = combine(
        container.airPodsScanner.state,
        container.diagnostics.notes,
        container.diagnostics.devices,
        container.repository.allDevices,
        container.repository.knownDevices()
    ) { ap, notes, diag, devices, entities -> Part2(ap, notes, diag, devices, entities) }

    val state: StateFlow<DiagnosticsUiState> = combine(
        part1,
        part2,
        container.repository.recentReadings(40),
        container.settings.state
    ) { p1, p2, recent, settings ->
        val names = HashMap<String, String>()
        p2.entities.forEach { names[it.address] = it.customName ?: it.name }
        p2.devices.forEach { names[it.key] = it.name }
        val connected = container.bluetooth.connected.value

        val keys = LinkedHashSet<String>()
        p2.devices.filter { !it.isPhone }.forEach { keys.add(it.key) }
        p2.diag.keys.forEach { keys.add(it) }

        val rows = keys.map { key ->
            val device = p2.devices.firstOrNull { it.key == key }
            val info = connected[key]
            val diag = p2.diag[key]
            val attempts = diag?.attempts?.values?.sortedBy { it.source.rank * -1 }.orEmpty()
            val (verdict, positive) = verdictFor(attempts, device)
            DeviceDiagRow(
                key = key,
                name = names[key] ?: diag?.name ?: key,
                type = device?.type ?: info?.type ?: DeviceType.GENERIC,
                connected = info != null,
                transport = when (info?.transport) {
                    BluetoothDevice.DEVICE_TYPE_LE -> "Bluetooth LE"
                    BluetoothDevice.DEVICE_TYPE_CLASSIC -> "Classic"
                    BluetoothDevice.DEVICE_TYPE_DUAL -> "Dual mode"
                    null -> "Not connected"
                    else -> "Unknown"
                } + if (info?.viaGatt == true) " · GATT link" else "",
                isFit3 = device?.isFit3 ?: info?.isFit3 ?: false,
                attempts = attempts,
                verdict = verdict,
                verdictPositive = positive
            )
        }.sortedWith(compareByDescending<DeviceDiagRow> { it.isFit3 }.thenByDescending { it.connected })

        DiagnosticsUiState(
            adapterState = p1.adapter,
            permissions = p1.permissions,
            serviceRunning = p1.serviceRunning,
            engineRunning = p1.engineRunning,
            scan = p1.scan,
            airPods = p2.airPods,
            airPodsModelSetting = settings?.airPodsModel ?: AirPodsModel.KEY_ANY,
            rssiThreshold = settings?.airPodsRssiThreshold ?: -65,
            notes = p2.notes,
            devices = rows,
            recent = recent.map {
                ReadingRow(
                    time = it.timestamp,
                    deviceName = names[it.address] ?: it.address,
                    component = it.component,
                    level = it.level,
                    charging = it.charging,
                    source = BatterySource.fromName(it.source)
                )
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DiagnosticsUiState())

    fun refresh() {
        container.refreshPermissions()
        container.monitor.refreshNow()
    }

    private fun verdictFor(attempts: List<SourceAttempt>, device: UnifiedDevice?): Pair<String, Boolean?> {
        val worked = attempts.filter { it.result == AttemptResult.WORKED }
        if (worked.isNotEmpty()) {
            return "Shares its battery via ${worked.joinToString(" and ") { it.source.label }}" to true
        }
        if (device?.airPods != null && device.level != null) {
            return "Battery comes from the AirPods broadcast" to true
        }
        val pending = attempts.isEmpty() || attempts.any { it.result == AttemptResult.PENDING }
        val official = attempts.firstOrNull { it.source == BatterySource.OFFICIAL }?.result
        val system = attempts.firstOrNull { it.source == BatterySource.SYSTEM }?.result
        return when {
            official?.isNegative == true && system?.isNegative == true ->
                "Doesn't share its battery with other apps" to false
            pending -> "Still checking…" to null
            else -> "No battery reported yet" to null
        }
    }

    @Suppress("unused")
    private fun componentLabel(component: String): String = when (component) {
        ReadingEntity.LEFT -> "Left"
        ReadingEntity.RIGHT -> "Right"
        ReadingEntity.CASE -> "Case"
        else -> ""
    }
}
