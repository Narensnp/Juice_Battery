package com.juice.battery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.juice.battery.data.AttemptResult
import com.juice.battery.data.DiagnosticsStore
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.SourceReading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Source 2 — Android's own battery reading for Bluetooth devices (hidden API).
 *
 *  - BluetoothDevice.getBatteryLevel() through reflection (-1 = unknown).
 *  - The "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" broadcast.
 *
 * Android fills these in from HFP (AT+IPHONEACCEV / AT+BIEV), the Battery Service and
 * vendor protocols. Hidden APIs may be blocked in future Android versions; any failure is
 * recorded once in Diagnostics and Juice carries on with the other sources.
 */
@SuppressLint("MissingPermission")
class SystemBatteryReader(
    private val context: Context,
    private val diagnostics: DiagnosticsStore
) {

    private val _readings = MutableStateFlow<Map<String, SourceReading>>(emptyMap())
    val readings: StateFlow<Map<String, SourceReading>> = _readings.asStateFlow()

    private var method: Method? = null

    @Volatile
    private var methodBlocked = false

    @Volatile
    private var registered = false

    private val names = HashMap<String, String>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action != ACTION_BATTERY_LEVEL_CHANGED) return
            try {
                val device = IntentCompat.getParcelableExtra(
                    intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java
                ) ?: return
                val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                val name = synchronized(names) { names[device.address] } ?: device.address
                if (level in 0..100) {
                    publish(device.address, level)
                    diagnostics.record(
                        device.address, name, BatterySource.SYSTEM, AttemptResult.WORKED,
                        "BATTERY_LEVEL_CHANGED broadcast: $level%"
                    )
                } else {
                    _readings.update { it - device.address }
                }
            } catch (e: Exception) {
                Log.w(TAG, "battery broadcast failed", e)
            }
        }
    }

    fun start() {
        if (registered) return
        try {
            // Sent by the Bluetooth stack (a separate app); protected broadcast, so EXPORTED is safe.
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(ACTION_BATTERY_LEVEL_CHANGED), ContextCompat.RECEIVER_EXPORTED
            )
            registered = true
        } catch (e: Exception) {
            diagnostics.noteOnce("battery_broadcast", "Couldn't listen for BATTERY_LEVEL_CHANGED: ${e.message}")
        }
    }

    fun stop() {
        if (!registered) return
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            // ignore
        }
        registered = false
    }

    /** Polls getBatteryLevel() for every connected device and drops readings of disconnected ones. */
    fun poll(devices: Collection<BtDeviceInfo>) {
        val addresses = devices.map { it.address }.toSet()
        _readings.update { current -> current.filterKeys { it in addresses } }
        synchronized(names) { devices.forEach { names[it.address] = it.name } }
        for (info in devices) {
            // null = the call failed (already recorded inside readLevel)
            val level: Int = readLevel(info) ?: continue
            if (level in 0..100) {
                publish(info.address, level)
                diagnostics.record(
                    info.address, info.name, BatterySource.SYSTEM, AttemptResult.WORKED,
                    "getBatteryLevel() = $level%"
                )
            } else if (_readings.value[info.address] == null) {
                // Keep a value that arrived through the broadcast; only report "no data" otherwise.
                diagnostics.record(
                    info.address, info.name, BatterySource.SYSTEM, AttemptResult.NO_DATA,
                    "Android reports the battery as unknown (-1): this device doesn't share it with the system"
                )
            }
        }
    }

    private fun readLevel(info: BtDeviceInfo): Int? {
        if (methodBlocked) {
            diagnostics.record(
                info.address, info.name, BatterySource.SYSTEM, AttemptResult.FAILED,
                "Hidden API getBatteryLevel() is blocked on this Android version"
            )
            return null
        }
        return try {
            val m = method ?: BluetoothDevice::class.java.getMethod("getBatteryLevel").also { method = it }
            (m.invoke(info.device) as? Int) ?: -1
        } catch (e: NoSuchMethodException) {
            blocked("getBatteryLevel() not found (hidden API blocked)")
            diagnostics.record(info.address, info.name, BatterySource.SYSTEM, AttemptResult.FAILED, "Hidden API blocked")
            null
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            if (cause is SecurityException) {
                diagnostics.record(
                    info.address, info.name, BatterySource.SYSTEM, AttemptResult.FAILED,
                    "Permission denied by Android: ${cause.message}"
                )
            } else {
                diagnostics.record(
                    info.address, info.name, BatterySource.SYSTEM, AttemptResult.FAILED,
                    "getBatteryLevel() threw ${cause?.javaClass?.simpleName}"
                )
            }
            null
        } catch (e: Exception) {
            blocked("getBatteryLevel() unavailable: ${e.javaClass.simpleName}")
            diagnostics.record(info.address, info.name, BatterySource.SYSTEM, AttemptResult.FAILED, "Hidden API unavailable")
            null
        }
    }

    private fun blocked(message: String) {
        methodBlocked = true
        diagnostics.noteOnce("hidden_battery_api", "$message. Juice keeps using the broadcast and other sources.")
    }

    private fun publish(address: String, level: Int) {
        val now = System.currentTimeMillis()
        _readings.update { it + (address to SourceReading(address, level, null, BatterySource.SYSTEM, now)) }
    }

    companion object {
        private const val TAG = "SystemBatteryReader"
        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
    }
}
