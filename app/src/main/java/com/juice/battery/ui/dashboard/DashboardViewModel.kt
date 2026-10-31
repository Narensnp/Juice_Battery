package com.juice.battery.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.juice.battery.AppContainer
import com.juice.battery.bluetooth.AdapterState
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.model.ReminderMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.util.PermissionState
import com.juice.battery.widget.WidgetUpdater
import com.juice.battery.work.WorkScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val adapterState: AdapterState = AdapterState.ON,
    val permissions: PermissionState? = null,
    val devices: List<UnifiedDevice> = emptyList(),
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val monitoringEnabled: Boolean = true
) {
    val phone: UnifiedDevice? get() = devices.firstOrNull { it.isPhone }

    /** Devices orbiting the phone in the hero view. */
    val satellites: List<UnifiedDevice>
        get() = devices.filter {
            !it.isPhone && (it.connected || it.airPodsNearby || it.status == DeviceStatus.REMINDER)
        }.take(6)

    val others: List<UnifiedDevice> get() = devices.filter { !it.isPhone }

    val hasConnectedDevice: Boolean get() = devices.any { !it.isPhone && it.connected }
}

class DashboardViewModel(private val container: AppContainer) : ViewModel() {

    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<DashboardUiState> = combine(
        container.repository.devices,
        container.bluetooth.adapterState,
        container.permissions,
        container.settings.state,
        refreshing
    ) { devices, adapter, permissions, settings, isRefreshing ->
        DashboardUiState(
            loading = devices.isEmpty(),
            refreshing = isRefreshing,
            adapterState = adapter,
            permissions = permissions,
            devices = devices,
            tempUnit = settings?.tempUnit ?: TempUnit.CELSIUS,
            monitoringEnabled = settings?.monitoringEnabled ?: true
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DashboardUiState())

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            container.refreshPermissions()
            container.monitor.refreshNow()
            delay(1_400L)
            refreshing.value = false
        }
    }

    fun justCharged(key: String) {
        viewModelScope.launch {
            val info = container.repository.justCharged(key)
            container.notifier.cancelReminder(key)
            info.remindAt?.let { WorkScheduler.scheduleReminder(container.appContext, key, it) }
            WidgetUpdater.update(container.appContext)
        }
    }

    fun useChargeReminders(key: String) {
        viewModelScope.launch {
            container.repository.setReminderMode(key, ReminderMode.ON)
        }
    }
}
