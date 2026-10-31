package com.juice.battery.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.juice.battery.bluetooth.PhoneBatteryMonitor
import com.juice.battery.data.DeviceMerger
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.db.ReadingEntity
import com.juice.battery.data.model.BatterySource
import com.juice.battery.juiceContainer
import com.juice.battery.widget.WidgetUpdater

/**
 * Every 30 minutes: logs a snapshot of current levels (so graphs have points even when
 * nothing changes), prunes history older than 30 days and refreshes the widget.
 */
class SnapshotWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val container = applicationContext.juiceContainer
            val db = container.database
            val now = System.currentTimeMillis()
            val snapshot = ArrayList<ReadingEntity>()

            PhoneBatteryMonitor.readNow(applicationContext)?.let { phone ->
                snapshot += ReadingEntity(
                    address = DeviceMerger.PHONE_KEY,
                    component = ReadingEntity.MAIN,
                    level = phone.level,
                    charging = phone.charging,
                    source = BatterySource.PHONE.name,
                    timestamp = now
                )
            }

            // Live Bluetooth readings only exist while monitoring runs.
            if (container.monitor.running.value) {
                container.repository.currentDevices()
                    .filter { !it.isPhone && it.status == DeviceStatus.LIVE && it.level != null && it.source != null }
                    .filter { d -> d.updatedAt?.let { now - it < 30 * 60_000L } == true }
                    .forEach { d ->
                        snapshot += ReadingEntity(
                            address = d.key,
                            component = ReadingEntity.MAIN,
                            level = d.level ?: 0,
                            charging = d.charging,
                            source = d.source?.name ?: BatterySource.SYSTEM.name,
                            timestamp = now
                        )
                    }
            }
            if (snapshot.isNotEmpty()) db.readingDao().insertAll(snapshot)

            container.repository.pruneOlderThan(now - 30L * 24 * 60 * 60 * 1000)
            WidgetUpdater.update(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
