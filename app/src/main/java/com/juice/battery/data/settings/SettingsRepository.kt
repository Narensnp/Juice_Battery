package com.juice.battery.data.settings

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.juice.battery.bluetooth.airpods.AirPodsModel
import com.juice.battery.data.model.MonitoringMode
import com.juice.battery.data.model.TempUnit
import com.juice.battery.data.model.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.io.IOException
import java.util.Locale

private val Context.juiceDataStore: DataStore<Preferences> by preferencesDataStore(name = "juice_settings")

data class JuiceSettings(
    val onboardingDone: Boolean = false,
    val monitoringEnabled: Boolean = true,
    val monitoringMode: MonitoringMode = MonitoringMode.ALWAYS,
    val lowAlertsEnabled: Boolean = true,
    val defaultLowThreshold: Int = 20,
    val fullChargeAlert: Boolean = false,
    val airPodsRssiThreshold: Int = -65,
    val airPodsModel: String = AirPodsModel.KEY_ANY,
    val caseOpenPopup: Boolean = true,
    val remindersEnabled: Boolean = true,
    val defaultChargeDays: Int = 7,
    val theme: ThemeMode = ThemeMode.DARK,
    val tempUnit: TempUnit = TempUnit.CELSIUS
)

/** All app settings, stored with Jetpack DataStore. */
class SettingsRepository(context: Context, scope: CoroutineScope) {

    private val dataStore = context.applicationContext.juiceDataStore

    private object Keys {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val monitoringEnabled = booleanPreferencesKey("monitoring_enabled")
        val monitoringMode = stringPreferencesKey("monitoring_mode")
        val lowAlertsEnabled = booleanPreferencesKey("low_alerts_enabled")
        val defaultLowThreshold = intPreferencesKey("default_low_threshold")
        val fullChargeAlert = booleanPreferencesKey("full_charge_alert")
        val airPodsRssiThreshold = intPreferencesKey("airpods_rssi_threshold")
        val airPodsModel = stringPreferencesKey("airpods_model")
        val caseOpenPopup = booleanPreferencesKey("case_open_popup")
        val remindersEnabled = booleanPreferencesKey("reminders_enabled")
        val defaultChargeDays = intPreferencesKey("default_charge_days")
        val theme = stringPreferencesKey("theme")
        val tempUnit = stringPreferencesKey("temp_unit")
    }

    val flow: Flow<JuiceSettings> = dataStore.data
        .catch { e ->
            if (e is IOException) {
                Log.w("SettingsRepository", "Reading settings failed, using defaults", e)
                emit(emptyPreferences())
            } else {
                throw e
            }
        }
        .map { prefs -> prefs.toSettings() }

    /** null until the first value has been read from disk. */
    val state: StateFlow<JuiceSettings?> = flow.stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun current(): JuiceSettings = flow.first()

    private fun Preferences.toSettings(): JuiceSettings {
        val defaults = JuiceSettings()
        return JuiceSettings(
            onboardingDone = this[Keys.onboardingDone] ?: defaults.onboardingDone,
            monitoringEnabled = this[Keys.monitoringEnabled] ?: defaults.monitoringEnabled,
            monitoringMode = MonitoringMode.fromName(this[Keys.monitoringMode]),
            lowAlertsEnabled = this[Keys.lowAlertsEnabled] ?: defaults.lowAlertsEnabled,
            defaultLowThreshold = this[Keys.defaultLowThreshold] ?: defaults.defaultLowThreshold,
            fullChargeAlert = this[Keys.fullChargeAlert] ?: defaults.fullChargeAlert,
            airPodsRssiThreshold = this[Keys.airPodsRssiThreshold] ?: defaults.airPodsRssiThreshold,
            airPodsModel = this[Keys.airPodsModel] ?: defaults.airPodsModel,
            caseOpenPopup = this[Keys.caseOpenPopup] ?: defaults.caseOpenPopup,
            remindersEnabled = this[Keys.remindersEnabled] ?: defaults.remindersEnabled,
            defaultChargeDays = this[Keys.defaultChargeDays] ?: defaults.defaultChargeDays,
            theme = ThemeMode.fromName(this[Keys.theme]),
            tempUnit = TempUnit.fromName(this[Keys.tempUnit]) ?: localeTempUnit()
        )
    }

    private fun localeTempUnit(): TempUnit {
        val country = Locale.getDefault().country.uppercase(Locale.ROOT)
        return if (country in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")) TempUnit.FAHRENHEIT else TempUnit.CELSIUS
    }

    private suspend fun update(block: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit { block(it) }
        } catch (e: IOException) {
            Log.w("SettingsRepository", "Saving settings failed", e)
        }
    }

    suspend fun setOnboardingDone(done: Boolean) = update { it[Keys.onboardingDone] = done }
    suspend fun setMonitoringEnabled(enabled: Boolean) = update { it[Keys.monitoringEnabled] = enabled }
    suspend fun setMonitoringMode(mode: MonitoringMode) = update { it[Keys.monitoringMode] = mode.name }
    suspend fun setLowAlertsEnabled(enabled: Boolean) = update { it[Keys.lowAlertsEnabled] = enabled }
    suspend fun setDefaultLowThreshold(value: Int) = update { it[Keys.defaultLowThreshold] = value.coerceIn(5, 50) }
    suspend fun setFullChargeAlert(enabled: Boolean) = update { it[Keys.fullChargeAlert] = enabled }
    suspend fun setAirPodsRssiThreshold(value: Int) = update { it[Keys.airPodsRssiThreshold] = value.coerceIn(-95, -35) }
    suspend fun setAirPodsModel(key: String) = update { it[Keys.airPodsModel] = key }
    suspend fun setCaseOpenPopup(enabled: Boolean) = update { it[Keys.caseOpenPopup] = enabled }
    suspend fun setRemindersEnabled(enabled: Boolean) = update { it[Keys.remindersEnabled] = enabled }
    suspend fun setDefaultChargeDays(days: Int) = update { it[Keys.defaultChargeDays] = days.coerceIn(1, 60) }
    suspend fun setTheme(theme: ThemeMode) = update { it[Keys.theme] = theme.name }
    suspend fun setTempUnit(unit: TempUnit) = update { it[Keys.tempUnit] = unit.name }
}
