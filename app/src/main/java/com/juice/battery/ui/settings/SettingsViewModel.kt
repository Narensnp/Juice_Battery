package com.juice.battery.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.juice.battery.AppContainer
import com.juice.battery.data.model.MonitoringMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.data.model.ThemeMode
import com.juice.battery.data.settings.JuiceSettings
import com.juice.battery.service.MonitorService
import com.juice.battery.util.PermissionState
import com.juice.battery.widget.WidgetUpdater
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: JuiceSettings? = null,
    val permissions: PermissionState? = null,
    val serviceRunning: Boolean = false
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    private val repo = container.settings

    val state: StateFlow<SettingsUiState> = combine(
        repo.state,
        container.permissions,
        container.monitor.serviceRunning
    ) { s, p, running -> SettingsUiState(s, p, running) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), SettingsUiState())

    fun refreshPermissions() = container.refreshPermissions()

    fun setMonitoringEnabled(enabled: Boolean) = viewModelScope.launch {
        repo.setMonitoringEnabled(enabled)
        if (enabled) MonitorService.start(container.appContext) else MonitorService.stop(container.appContext)
    }

    fun setMonitoringMode(mode: MonitoringMode) = viewModelScope.launch { repo.setMonitoringMode(mode) }
    fun setLowAlertsEnabled(enabled: Boolean) = viewModelScope.launch { repo.setLowAlertsEnabled(enabled) }
    fun setDefaultLowThreshold(value: Int) = viewModelScope.launch { repo.setDefaultLowThreshold(value) }
    fun setFullChargeAlert(enabled: Boolean) = viewModelScope.launch { repo.setFullChargeAlert(enabled) }
    fun setRssiThreshold(value: Int) = viewModelScope.launch { repo.setAirPodsRssiThreshold(value) }
    fun setCaseOpenPopup(enabled: Boolean) = viewModelScope.launch { repo.setCaseOpenPopup(enabled) }
    fun setRemindersEnabled(enabled: Boolean) = viewModelScope.launch { repo.setRemindersEnabled(enabled) }
    fun setDefaultChargeDays(days: Int) = viewModelScope.launch { repo.setDefaultChargeDays(days) }
    fun setTempUnit(unit: TempUnit) = viewModelScope.launch {
        repo.setTempUnit(unit)
        WidgetUpdater.update(container.appContext)
    }

    fun setTheme(theme: ThemeMode) = viewModelScope.launch { repo.setTheme(theme) }

    fun setAirPodsModel(key: String) = viewModelScope.launch {
        val previous = repo.current().airPodsModel
        repo.setAirPodsModel(key)
        if (previous != key) container.airPodsScanner.forget()
    }

    fun finishOnboarding() = viewModelScope.launch {
        repo.setOnboardingDone(true)
        container.refreshPermissions()
        if (repo.current().monitoringEnabled) MonitorService.start(container.appContext)
    }

    fun restartOnboarding() = viewModelScope.launch { repo.setOnboardingDone(false) }
}
