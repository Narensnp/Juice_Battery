package com.juice.battery.work

import android.content.Context
import android.util.Log
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** WorkManager jobs: periodic history snapshots and charge reminders (no foreground service needed). */
object WorkScheduler {

    private const val SNAPSHOT_WORK = "juice_snapshot"
    private const val REMINDER_CHECK_WORK = "juice_reminder_check"

    fun ensurePeriodicWork(context: Context) {
        try {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                SNAPSHOT_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SnapshotWorker>(30, TimeUnit.MINUTES).build()
            )
            wm.enqueueUniquePeriodicWork(
                REMINDER_CHECK_WORK,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ChargeReminderWorker>(6, TimeUnit.HOURS).build()
            )
        } catch (e: Exception) {
            Log.w("WorkScheduler", "Scheduling periodic work failed", e)
        }
    }

    /** Schedules a one-off reminder check at [atMillis] for one device. */
    fun scheduleReminder(context: Context, key: String, atMillis: Long) {
        try {
            val delay = (atMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<ChargeReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(ChargeReminderWorker.KEY_DEVICE to key))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "juice_reminder_$key",
                ExistingWorkPolicy.REPLACE,
                request
            )
        } catch (e: Exception) {
            Log.w("WorkScheduler", "Scheduling reminder failed", e)
        }
    }
}
