package com.juice.battery.data

import android.content.Context
import com.juice.battery.bluetooth.BluetoothCenter
import com.juice.battery.bluetooth.BtDeviceInfo
import com.juice.battery.bluetooth.GattBatteryReader
import com.juice.battery.bluetooth.PhoneBatteryMonitor
import com.juice.battery.bluetooth.SystemBatteryReader
import com.juice.battery.bluetooth.airpods.AirPodsScanner
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.db.ChargeEventEntity
import com.juice.battery.data.db.ConnectionEventEntity
import com.juice.battery.data.db.DeviceEntity
import com.juice.battery.data.db.JuiceDatabase
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.DeviceType
import com.juice.battery.data.model.PhoneBattery
import com.juice.battery.data.model.ReminderMode
import com.juice.battery.data.model.SourceReading
import com.juice.battery.data.settings.JuiceSettings
import com.juice.battery.data.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/**
 * Single source of truth for the UI, widget and notifications: merges the live sources,
 * the Room database and settings into one de-duplicated device list.
 */
class DeviceRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: JuiceDatabase,
    private val settings: SettingsRepository,
    private val bluetooth: BluetoothCenter,
    private val phoneMonitor: PhoneBatteryMonitor,
    private val systemReader: SystemBatteryReader,
    private val gattReader: GattBatteryReader,
    private val airPodsScanner: AirPodsScanner,
    private val diagnostics: DiagnosticsStore
) {

    private data class LiveInputs(
        val phone: PhoneBattery?,
        val connected: Map<String, BtDeviceInfo>,
        val system: Map<String, SourceReading>,
        val gatt: Map<String, SourceReading>,
        val airPods: AirPodsState?
    )

    private data class StoredInputs(
        val entities: List<DeviceEntity>,
        val chargeEvents: List<ChargeEventEntity>,
        val settings: JuiceSettings,
        val diagnostics: Map<String, DeviceDiagnostics>
    )

    private val live: Flow<LiveInputs> = combine(
        phoneMonitor.state,
        bluetooth.connected,
        systemReader.readings,
        gattReader.readings,
        airPodsScanner.state
    ) { phone, connected, system, gatt, airPods ->
        LiveInputs(phone, connected, system, gatt, airPods)
    }

    private val stored: Flow<StoredInputs> = combine(
        db.deviceDao().observeAll(),
        db.chargeEventDao().observeAll(),
        settings.flow,
        diagnostics.devices
    ) { entities, events, s, diag ->
        StoredInputs(entities, events, s, diag)
    }

    /** Re-evaluates "x min ago" and "days since charge" once a minute. */
    private val ticker: Flow<Long> = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(60_000L)
        }
    }

    /** Every device, including hidden ones. */
    val allDevices: StateFlow<List<UnifiedDevice>> = combine(live, stored, ticker) { l, s, _ ->
        DeviceMerger.merge(
            MergeInputs(
                now = System.currentTimeMillis(),
                phone = l.phone,
                connected = l.connected,
                system = l.system,
                gatt = l.gatt,
                airPods = l.airPods,
                entities = s.entities,
                chargeEvents = s.chargeEvents,
                settings = s.settings,
                diagnostics = s.diagnostics
            )
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000L), emptyList())

    /** Devices shown on the dashboard (hidden devices removed). */
    val devices: Flow<List<UnifiedDevice>> = allDevices.map { list -> list.filter { !it.hidden } }

    /** A fresh merge without needing anyone subscribed (widget, workers). */
    suspend fun currentDevices(): List<UnifiedDevice> = withContext(Dispatchers.Default) {
        DeviceMerger.merge(
            MergeInputs(
                now = System.currentTimeMillis(),
                phone = phoneMonitor.state.value ?: PhoneBatteryMonitor.readNow(context),
                connected = bluetooth.connected.value,
                system = systemReader.readings.value,
                gatt = gattReader.readings.value,
                airPods = airPodsScanner.state.value ?: AirPodsScanner.readPersisted(context),
                entities = db.deviceDao().all(),
                chargeEvents = db.chargeEventDao().all(),
                settings = settings.current(),
                diagnostics = diagnostics.devices.value
            )
        )
    }

    suspend fun widgetItems(): List<WidgetItem> = DeviceMerger.toWidgetItems(currentDevices())

    // ---- History ----

    fun readings(address: String, since: Long): Flow<List<ReadingEntity>> =
        db.readingDao().observeSince(address, since)

    suspend fun readingsSince(address: String, since: Long): List<ReadingEntity> =
        db.readingDao().since(address, since)

    fun recentReadings(limit: Int): Flow<List<ReadingEntity>> = db.readingDao().observeRecent(limit)

    fun connectionEvents(address: String, limit: Int = 30): Flow<List<ConnectionEventEntity>> =
        db.connectionEventDao().observeFor(address, limit)

    fun knownDevices(): Flow<List<DeviceEntity>> = db.deviceDao().observeAll()

    // ---- Events from Bluetooth ----

    suspend fun onConnectionChange(address: String, name: String, type: DeviceType, connected: Boolean, timestamp: Long) {
        val dao = db.deviceDao()
        dao.insertIgnore(
            DeviceEntity(
                address = address,
                name = name,
                type = type.name,
                isAppleAudio = com.juice.battery.bluetooth.DeviceClassifier.isAppleAudio(name),
                isFit3 = com.juice.battery.bluetooth.DeviceClassifier.isGalaxyFit3(name),
                firstSeen = timestamp,
                lastSeen = timestamp
            )
        )
        dao.updateLastSeen(address, timestamp)
        db.connectionEventDao().insert(
            ConnectionEventEntity(address = address, name = name, connected = connected, timestamp = timestamp)
        )
    }

    /** Makes sure a connected device exists in the database and refreshes its name / last seen. */
    suspend fun upsertPresence(info: BtDeviceInfo, now: Long) {
        val dao = db.deviceDao()
        dao.insertIgnore(
            DeviceEntity(
                address = info.address,
                name = info.name,
                type = info.type.name,
                isAppleAudio = info.isAppleAudio,
                isFit3 = info.isFit3,
                firstSeen = now,
                lastSeen = now
            )
        )
        dao.updatePresence(info.address, info.name, info.type.name, info.isAppleAudio, info.isFit3, now)
    }

    suspend fun ensurePhoneEntity() {
        val now = System.currentTimeMillis()
        db.deviceDao().insertIgnore(
            DeviceEntity(
                address = DeviceMerger.PHONE_KEY,
                name = DeviceMerger.PHONE_NAME,
                type = DeviceType.PHONE.name,
                firstSeen = now,
                lastSeen = now
            )
        )
    }

    // ---- Per-device settings ----

    suspend fun setCustomName(key: String, name: String?) =
        db.deviceDao().setCustomName(key, name?.trim()?.takeIf { it.isNotEmpty() })

    suspend fun setAlertThreshold(key: String, threshold: Int?) {
        db.deviceDao().setAlertThreshold(key, threshold)
        db.deviceDao().setLowAlertSent(key, false)
    }

    suspend fun setHidden(key: String, hidden: Boolean) = db.deviceDao().setHidden(key, hidden)

    suspend fun setReminderMode(key: String, mode: ReminderMode) = db.deviceDao().setReminderMode(key, mode.code)

    /** "Just charged": records a charge, resets the reminder and schedules the next one. */
    suspend fun justCharged(key: String): ReminderInfo {
        val now = System.currentTimeMillis()
        val dao = db.deviceDao()
        if (dao.get(key) == null && key != DeviceMerger.VIRTUAL_AIRPODS_KEY) {
            dao.insertIgnore(
                DeviceEntity(address = key, name = key, type = DeviceType.GENERIC.name, firstSeen = now, lastSeen = now)
            )
        }
        db.chargeEventDao().insert(ChargeEventEntity(address = key, timestamp = now))
        dao.setReminderNotifiedFor(key, null)
        val entity = dao.get(key)
        if (entity != null && ReminderMode.fromCode(entity.reminderMode) == ReminderMode.OFF) {
            dao.setReminderMode(key, ReminderMode.ON.code)
        }
        val events = db.chargeEventDao().forAddress(key)
        return ReminderCalculator.reminderInfo(events, settings.current().defaultChargeDays, now)
    }

    suspend fun undoLastCharge(key: String) {
        val last = db.chargeEventDao().forAddress(key).lastOrNull() ?: return
        db.chargeEventDao().delete(last.id)
    }

    suspend fun forgetDevice(key: String) {
        if (key == DeviceMerger.PHONE_KEY) return
        db.deviceDao().delete(key)
    }

    suspend fun pruneOlderThan(cutoff: Long) {
        db.readingDao().deleteOlderThan(cutoff)
        db.connectionEventDao().deleteOlderThan(cutoff)
    }
}
