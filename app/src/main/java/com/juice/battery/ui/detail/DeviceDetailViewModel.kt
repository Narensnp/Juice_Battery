package com.juice.battery.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.juice.battery.AppContainer
import com.juice.battery.data.DeviceMerger
import com.juice.battery.data.ReminderCalculator
import com.juice.battery.data.SourceAttempt
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.data.db.ConnectionEventEntity
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.ReminderMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.widget.WidgetUpdater
import com.juice.battery.work.WorkScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryRange(val label: String, val millis: Long) {
    DAY("24 h", 24L * 60 * 60 * 1000),
    WEEK("7 days", 7L * 24 * 60 * 60 * 1000)
}

data class DetailUiState(
    val loading: Boolean = true,
    val device: UnifiedDevice? = null,
    val range: HistoryRange = HistoryRange.DAY,
    val readings: List<ReadingEntity> = emptyList(),
    val rangeStart: Long = 0L,
    val rangeEnd: Long = 0L,
    val events: List<ConnectionEventEntity> = emptyList(),
    val hoursRemaining: Double? = null,
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val defaultThreshold: Int = 20,
    val attempts: Map<BatterySource, SourceAttempt> = emptyMap()
)

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceDetailViewModel(
    private val container: AppContainer,
    val key: String
) : ViewModel() {

    private val range = MutableStateFlow(HistoryRange.DAY)

    private val readings = range.flatMapLatest { r ->
        val now = System.currentTimeMillis()
        container.repository.readings(key, now - r.millis).map { list -> Triple(r, now, list) }
    }

    private val device = container.repository.allDevices.map { list -> list.firstOrNull { it.key == key } }

    val state: StateFlow<DetailUiState> = combine(
        device,
        readings,
        container.repository.connectionEvents(key),
        container.settings.state,
        container.diagnostics.devices
    ) { d, (r, now, list), events, settings, diagnostics ->
        val mainReadings = list.filter { it.component == ReadingEntity.MAIN }
        DetailUiState(
            loading = false,
            device = d,
            range = r,
            readings = list,
            rangeStart = now - r.millis,
            rangeEnd = System.currentTimeMillis(),
            events = events,
            hoursRemaining = ReminderCalculator.hoursRemaining(mainReadings, d?.level, d?.charging ?: false, System.currentTimeMillis()),
            tempUnit = settings?.tempUnit ?: TempUnit.CELSIUS,
            defaultThreshold = settings?.defaultLowThreshold ?: 20,
            attempts = diagnostics[key]?.attempts ?: emptyMap()
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), DetailUiState())

    fun setRange(newRange: HistoryRange) {
        range.value = newRange
    }

    fun rename(name: String) {
        viewModelScope.launch { container.repository.setCustomName(key, name) }
    }

    fun setThreshold(threshold: Int?) {
        viewModelScope.launch { container.repository.setAlertThreshold(key, threshold) }
    }

    fun setHidden(hidden: Boolean) {
        viewModelScope.launch {
            container.repository.setHidden(key, hidden)
            WidgetUpdater.update(container.appContext)
        }
    }

    fun setReminderMode(mode: ReminderMode) {
        viewModelScope.launch { container.repository.setReminderMode(key, mode) }
    }

    fun justCharged() {
        viewModelScope.launch {
            val info = container.repository.justCharged(key)
            container.notifier.cancelReminder(key)
            info.remindAt?.let { WorkScheduler.scheduleReminder(container.appContext, key, it) }
            WidgetUpdater.update(container.appContext)
        }
    }

    fun undoLastCharge() {
        viewModelScope.launch { container.repository.undoLastCharge(key) }
    }

    fun forget(onDone: () -> Unit) {
        viewModelScope.launch {
            container.repository.forgetDevice(key)
            onDone()
        }
    }

    val canForget: Boolean get() = key != DeviceMerger.PHONE_KEY && key != DeviceMerger.VIRTUAL_AIRPODS_KEY
}
