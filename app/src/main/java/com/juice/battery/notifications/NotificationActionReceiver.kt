package com.juice.battery.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.juice.battery.juiceContainer
import com.juice.battery.widget.WidgetUpdater
import com.juice.battery.work.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Handles the "Just charged" button on charge-reminder notifications. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_JUST_CHARGED) return
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val container = context.applicationContext.juiceContainer
                val info = container.repository.justCharged(key)
                container.notifier.cancelReminder(key)
                info.remindAt?.let { WorkScheduler.scheduleReminder(context, key, it) }
                WidgetUpdater.update(context)
            } catch (e: Exception) {
                Log.w("NotificationAction", "Just charged failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_JUST_CHARGED = "com.juice.battery.action.JUST_CHARGED"
        const val EXTRA_KEY = "device_key"
    }
}
