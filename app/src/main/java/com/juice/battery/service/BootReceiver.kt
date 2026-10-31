package com.juice.battery.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.juice.battery.juiceContainer
import com.juice.battery.work.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Restarts monitoring after a reboot or an app update, if it was turned on. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = context.applicationContext.juiceContainer.settings.current()
                WorkScheduler.ensurePeriodicWork(context)
                if (settings.onboardingDone && settings.monitoringEnabled) {
                    MonitorService.start(context)
                }
            } catch (e: Exception) {
                Log.w("BootReceiver", "Restart after $action failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
