package com.juice.battery.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.juice.battery.MainActivity
import com.juice.battery.R
import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.util.Permissions

/** Builds and posts every notification Juice shows. */
class Notifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    fun createChannels() {
        try {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val monitor = NotificationChannel(
                CHANNEL_MONITOR, context.getString(R.string.channel_monitor), NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = context.getString(R.string.channel_monitor_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            val alerts = NotificationChannel(
                CHANNEL_ALERTS, context.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_alerts_desc)
                enableLights(true)
                lightColor = Color.rgb(61, 255, 160)
            }
            val case = NotificationChannel(
                CHANNEL_CASE, context.getString(R.string.channel_case), NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_case_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            val reminders = NotificationChannel(
                CHANNEL_REMINDERS, context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.channel_reminders_desc)
            }
            nm.createNotificationChannels(listOf(monitor, alerts, case, reminders))
        } catch (e: Exception) {
            Log.w(TAG, "createChannels failed", e)
        }
    }

    private fun openAppIntent(requestCode: Int = 0, deviceKey: String? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (deviceKey != null) putExtra(MainActivity.EXTRA_DEVICE_KEY, deviceKey)
        }
        return PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** The quiet persistent notification of the foreground service. */
    fun buildOngoing(summary: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_juice)
            .setContentTitle(summary)
            .setContentText("Juice is watching your devices")
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    fun updateOngoing(summary: String) {
        post(ONGOING_ID, buildOngoing(summary))
    }

    fun showLowBattery(key: String, name: String, level: Int, threshold: Int) {
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_juice)
            .setContentTitle("$name is low: $level%")
            .setContentText("Below your $threshold% alert. Time to charge it.")
            .setContentIntent(openAppIntent(key.hashCode(), key))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        post(LOW_BASE + (key.hashCode() and 0xFFFF), n)
    }

    fun showFullyCharged(key: String, name: String) {
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_juice)
            .setContentTitle("$name is fully charged")
            .setContentText("You can unplug it now.")
            .setContentIntent(openAppIntent(key.hashCode(), key))
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        post(FULL_BASE + (key.hashCode() and 0xFFFF), n)
    }

    /** iPhone-style heads-up popup when the AirPods case is opened near the phone. */
    fun showCaseOpened(state: AirPodsState, deviceKey: String?) {
        fun fmt(level: Int?, charging: Boolean): String =
            (level?.let { "$it%" } ?: "—") + if (charging) " ⚡" else ""

        val title = state.displayName
        val text = if (state.single) {
            "Battery ${fmt(state.left.level, state.left.charging)}"
        } else {
            "L ${fmt(state.left.level, state.left.charging)}   ·   R ${fmt(state.right.level, state.right.charging)}   ·   Case ${fmt(state.case.level, state.case.charging)}"
        }
        val n = NotificationCompat.Builder(context, CHANNEL_CASE)
            .setSmallIcon(R.drawable.ic_stat_juice)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent(CASE_ID, deviceKey))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setTimeoutAfter(20_000L)
            .build()
        post(CASE_ID, n)
    }

    fun showChargeReminder(key: String, name: String, daysSince: Int, typicalDays: Int) {
        val justCharged = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_JUST_CHARGED
            putExtra(NotificationActionReceiver.EXTRA_KEY, key)
        }
        val justChargedPi = PendingIntent.getBroadcast(
            context, key.hashCode(), justCharged, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_stat_juice)
            .setContentTitle("Charge your $name soon")
            .setContentText("Charged $daysSince ${if (daysSince == 1) "day" else "days"} ago · usually lasts ~$typicalDays days")
            .setContentIntent(openAppIntent(key.hashCode(), key))
            .addAction(0, "Just charged", justChargedPi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        post(reminderId(key), n)
    }

    fun cancelReminder(key: String) {
        try {
            manager.cancel(reminderId(key))
        } catch (e: Exception) {
            // ignore
        }
    }

    private fun reminderId(key: String) = REMINDER_BASE + (key.hashCode() and 0xFFFF)

    @SuppressLint("MissingPermission")
    private fun post(id: Int, notification: Notification) {
        if (!Permissions.hasNotifications(context)) return
        try {
            manager.notify(id, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "notify denied", e)
        } catch (e: Exception) {
            Log.w(TAG, "notify failed", e)
        }
    }

    companion object {
        private const val TAG = "Notifier"
        const val CHANNEL_MONITOR = "monitor"
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_CASE = "case_popup"
        const val CHANNEL_REMINDERS = "reminders"

        const val ONGOING_ID = 1
        const val CASE_ID = 2
        private const val LOW_BASE = 0x10000
        private const val FULL_BASE = 0x20000
        private const val REMINDER_BASE = 0x30000
    }
}
