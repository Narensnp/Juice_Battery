package com.juice.battery.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.juice.battery.data.DeviceStatus
import com.juice.battery.data.UnifiedDevice
import com.juice.battery.juiceContainer
import com.juice.battery.notifications.Notifier
import com.juice.battery.util.Permissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service (type "connectedDevice") that keeps monitoring running in the
 * background, with a quiet persistent notification like "AirPods 70% · Phone 82%".
 */
class MonitorService : Service() {

    private var scope: CoroutineScope? = null
    private var lastSummary: String? = null
    private var lastUpdateAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }
        // Android 14+ requires a Bluetooth runtime permission for this service type.
        if (!Permissions.hasConnect(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val container = applicationContext.juiceContainer
        try {
            ServiceCompat.startForeground(
                this,
                Notifier.ONGOING_ID,
                container.notifier.buildOngoing(lastSummary ?: "Juice is running"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } catch (e: Exception) {
            // e.g. ForegroundServiceStartNotAllowedException or a missing permission.
            Log.w(TAG, "startForeground failed", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (scope == null) {
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            scope = newScope
            container.monitor.acquire(BatteryMonitor.TAG_SERVICE)
            newScope.launch {
                container.repository.devices.collect { devices -> updateSummary(devices) }
            }
        }
        return START_STICKY
    }

    private fun updateSummary(devices: List<UnifiedDevice>) {
        val summary = summarize(devices)
        val now = System.currentTimeMillis()
        if (summary == lastSummary) return
        if (now - lastUpdateAt < 5_000L && lastSummary != null) return
        lastSummary = summary
        lastUpdateAt = now
        applicationContext.juiceContainer.notifier.updateOngoing(summary)
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        applicationContext.juiceContainer.monitor.release(BatteryMonitor.TAG_SERVICE)
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
            // ignore
        }
    }

    companion object {
        private const val TAG = "MonitorService"
        const val ACTION_STOP = "com.juice.battery.action.STOP_MONITORING"

        /** e.g. "AirPods 70% · Phone 82%" */
        fun summarize(devices: List<UnifiedDevice>): String {
            val parts = devices
                .filter { it.level != null && (it.connected || it.airPodsNearby) && it.status == DeviceStatus.LIVE }
                .sortedBy { if (it.isPhone) 1 else 0 }
                .take(4)
                .map { d ->
                    val name = if (d.isPhone) "Phone" else d.name.take(14)
                    "$name ${d.level}%" + if (d.charging) "⚡" else ""
                }
            return if (parts.isEmpty()) "Juice is watching your devices" else parts.joinToString(" · ")
        }

        fun start(context: Context) {
            if (!Permissions.hasConnect(context)) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, MonitorService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't start monitoring service", e)
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, MonitorService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't stop monitoring service", e)
            }
        }
    }
}
