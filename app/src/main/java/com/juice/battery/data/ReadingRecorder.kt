package com.juice.battery.data

import android.content.Context
import android.util.Log
import com.juice.battery.bluetooth.BtDeviceInfo
import com.juice.battery.data.db.JuiceDatabase
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.settings.JuiceSettings
import com.juice.battery.notifications.Notifier
import com.juice.battery.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Side effects of new readings, run while monitoring is active:
 *  - log readings to Room whenever they change,
 *  - keep each device's last level / last seen up to date,
 *  - low battery and fully-charged alerts (once per discharge / charge cycle),
 *  - refresh the home screen widget.
 */
class ReadingRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val db: JuiceDatabase,
    private val repository: DeviceRepository,
    private val notifier: Notifier
) {

    private data class Logged(val level: Int, val charging: Boolean)

    private val mutex = Mutex()
    private val lastLogged = HashMap<String, Logged>()
    private val presenceWrittenAt = HashMap<String, Long>()
    private val alertFlags = HashMap<String, Pair<Boolean, Boolean>>() // key -> (lowSent, fullSent)
    private var lastWidgetSignature: String? = null
    private var lastWidgetAt = 0L
    private var pendingWidgetJob: Job? = null

    suspend fun recordPresence(connected: Collection<BtDeviceInfo>) = mutex.withLock {
        val now = System.currentTimeMillis()
        for (info in connected) {
            val last = presenceWrittenAt[info.address] ?: 0L
            if (now - last < PRESENCE_INTERVAL_MS) continue
            presenceWrittenAt[info.address] = now
            try {
                repository.upsertPresence(info, now)
            } catch (e: Exception) {
                Log.w(TAG, "upsertPresence failed", e)
            }
        }
    }

    suspend fun process(devices: List<UnifiedDevice>, settings: JuiceSettings) = mutex.withLock {
        val now = System.currentTimeMillis()
        for (d in devices) {
            try {
                logDevice(d, now)
                checkAlerts(d, settings)
            } catch (e: Exception) {
                Log.w(TAG, "processing ${d.key} failed", e)
            }
        }
        maybeUpdateWidget(devices, now)
    }

    private suspend fun logDevice(d: UnifiedDevice, now: Long) {
        val level = d.level ?: return
        val source = d.source ?: return
        if (d.status != DeviceStatus.LIVE) return
        val updatedAt = d.updatedAt ?: now
        // Only log fresh values (not stale "last known" carried over from earlier).
        if (now - updatedAt > FRESH_MS && source != BatterySource.PHONE) return

        val readings = ArrayList<ReadingEntity>()
        if (changed(d.key, ReadingEntity.MAIN, level, d.charging)) {
            readings += ReadingEntity(
                address = d.key, component = ReadingEntity.MAIN, level = level,
                charging = d.charging, source = source.name, timestamp = now
            )
            if (d.key != DeviceMerger.VIRTUAL_AIRPODS_KEY) {
                db.deviceDao().updateLastReading(d.key, level, d.charging, source.name, now)
                if (d.connected) db.deviceDao().updateLastSeen(d.key, now)
            }
        }
        val ap = d.airPods
        if (ap != null && ap.isFresh(now, FRESH_MS)) {
            fun add(component: String, value: Int?, charging: Boolean, at: Long?) {
                if (value == null || at == null || now - at > FRESH_MS) return
                if (changed(d.key, component, value, charging)) {
                    readings += ReadingEntity(
                        address = d.key, component = component, level = value, charging = charging,
                        source = BatterySource.AIRPODS.name, timestamp = now
                    )
                }
            }
            add(ReadingEntity.LEFT, ap.left.level, ap.left.charging, ap.left.updatedAt)
            if (!ap.single) {
                add(ReadingEntity.RIGHT, ap.right.level, ap.right.charging, ap.right.updatedAt)
                add(ReadingEntity.CASE, ap.case.level, ap.case.charging, ap.case.updatedAt)
            }
        }
        if (readings.isNotEmpty()) db.readingDao().insertAll(readings)
    }

    private fun changed(key: String, component: String, level: Int, charging: Boolean): Boolean {
        val id = "$key/$component"
        val previous = lastLogged[id]
        if (previous == Logged(level, charging)) return false
        lastLogged[id] = Logged(level, charging)
        return true
    }

    private suspend fun flagsFor(key: String): Pair<Boolean, Boolean> {
        alertFlags[key]?.let { return it }
        val entity = if (key == DeviceMerger.VIRTUAL_AIRPODS_KEY) null else db.deviceDao().get(key)
        val flags = (entity?.lowAlertSent ?: false) to (entity?.fullAlertSent ?: false)
        alertFlags[key] = flags
        return flags
    }

    private suspend fun setFlags(key: String, low: Boolean, full: Boolean) {
        val old = alertFlags[key]
        alertFlags[key] = low to full
        if (key == DeviceMerger.VIRTUAL_AIRPODS_KEY) return
        if (old?.first != low) db.deviceDao().setLowAlertSent(key, low)
        if (old?.second != full) db.deviceDao().setFullAlertSent(key, full)
    }

    private suspend fun checkAlerts(d: UnifiedDevice, settings: JuiceSettings) {
        val level = d.level ?: return
        if (d.status != DeviceStatus.LIVE || d.hidden) return
        val (lowSent, fullSent) = flagsFor(d.key)
        var low = lowSent
        var full = fullSent
        val threshold = d.alertThreshold

        // Low battery: once per discharge cycle; re-armed after charging or climbing 5% above.
        if (settings.lowAlertsEnabled && !d.charging && level <= threshold && !low) {
            notifier.showLowBattery(d.key, d.name, level, threshold)
            low = true
        } else if (low && (d.charging || level >= threshold + 5)) {
            low = false
        }

        // Fully charged: once per charge cycle; re-armed after unplugging or dropping below 95%.
        val isFull = level >= 100 && d.charging
        if (settings.fullChargeAlert && isFull && !full) {
            notifier.showFullyCharged(d.key, d.name)
            full = true
        } else if (full && (!d.charging || level < 95)) {
            full = false
        }

        if (low != lowSent || full != fullSent) setFlags(d.key, low, full)
    }

    private fun maybeUpdateWidget(devices: List<UnifiedDevice>, now: Long) {
        val signature = DeviceMerger.toWidgetItems(devices).joinToString("|") {
            "${it.name}:${it.kind}:${it.level}:${it.charging}:${it.left}:${it.right}:${it.case}:${it.daysSinceCharge}"
        }
        if (signature == lastWidgetSignature) return
        lastWidgetSignature = signature
        if (now - lastWidgetAt >= WIDGET_MIN_INTERVAL_MS) {
            lastWidgetAt = now
            scope.launch { WidgetUpdater.update(context) }
        } else if (pendingWidgetJob?.isActive != true) {
            pendingWidgetJob = scope.launch {
                delay(WIDGET_MIN_INTERVAL_MS)
                lastWidgetAt = System.currentTimeMillis()
                WidgetUpdater.update(context)
            }
        }
    }

    companion object {
        private const val TAG = "ReadingRecorder"
        private const val FRESH_MS = 10 * 60_000L
        private const val PRESENCE_INTERVAL_MS = 5 * 60_000L
        private const val WIDGET_MIN_INTERVAL_MS = 30_000L
    }
}
