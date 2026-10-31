package com.juice.battery.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.juice.battery.data.DeviceStatus
import com.juice.battery.juiceContainer
import kotlin.math.roundToInt

/**
 * Sends "charge soon" reminders for devices that don't report their battery, a day before
 * they're likely to run out (based on the learned days-between-charges).
 */
class ChargeReminderWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val container = applicationContext.juiceContainer
            val settings = container.settings.current()
            if (!settings.remindersEnabled) return Result.success()
            val dao = container.database.deviceDao()
            val now = System.currentTimeMillis()
            val onlyKey = inputData.getString(KEY_DEVICE)

            container.repository.currentDevices()
                .filter { it.status == DeviceStatus.REMINDER || (it.reminder != null && it.level == null) }
                .filter { onlyKey == null || it.key == onlyKey }
                .forEach { device ->
                    val info = device.reminder ?: return@forEach
                    val lastCharge = info.lastChargedAt ?: return@forEach
                    val remindAt = info.remindAt ?: return@forEach
                    if (now < remindAt) {
                        // Too early: make sure a precise one-off check is scheduled.
                        WorkScheduler.scheduleReminder(applicationContext, device.key, remindAt)
                        return@forEach
                    }
                    val entity = dao.get(device.key)
                    if (entity?.reminderNotifiedFor == lastCharge) return@forEach
                    container.notifier.showChargeReminder(
                        key = device.key,
                        name = device.name,
                        daysSince = (info.daysSinceCharge ?: 0.0).toInt(),
                        typicalDays = info.typicalDays.roundToInt()
                    )
                    if (entity != null) dao.setReminderNotifiedFor(device.key, lastCharge)
                }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_DEVICE = "device_key"
    }
}
