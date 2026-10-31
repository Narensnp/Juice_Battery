package com.juice.battery.bluetooth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.juice.battery.data.model.PhoneBattery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** "This phone": level, charging state and temperature from BatteryManager. */
class PhoneBatteryMonitor(private val context: Context) {

    private val _state = MutableStateFlow(readNow(context))
    val state: StateFlow<PhoneBattery?> = _state.asStateFlow()

    @Volatile
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            parse(intent)?.let { _state.value = it }
        }
    }

    fun start() {
        if (registered) return
        try {
            val sticky = ContextCompat.registerReceiver(
                context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED
            )
            registered = true
            sticky?.let { parse(it) }?.let { _state.value = it }
        } catch (e: Exception) {
            Log.w("PhoneBatteryMonitor", "register failed", e)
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

    fun refresh() {
        readNow(context)?.let { _state.value = it }
    }

    companion object {
        /** Reads the sticky ACTION_BATTERY_CHANGED intent without registering a receiver. */
        fun readNow(context: Context): PhoneBattery? = try {
            val intent = ContextCompat.registerReceiver(
                context, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED
            )
            intent?.let { parse(it) }
        } catch (e: Exception) {
            null
        }

        fun parse(intent: Intent): PhoneBattery? {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level < 0 || scale <= 0) return null
            val percent = (level * 100f / scale).toInt().coerceIn(0, 100)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
            val plugType = when (plugged) {
                BatteryManager.BATTERY_PLUGGED_AC -> "Wired"
                BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
                0 -> null
                else -> "Dock"
            }
            val tempRaw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val temp = if (tempRaw == Int.MIN_VALUE) null else tempRaw / 10f
            return PhoneBattery(
                level = percent,
                charging = charging,
                full = status == BatteryManager.BATTERY_STATUS_FULL,
                plugType = plugType,
                temperatureC = temp,
                timestamp = System.currentTimeMillis()
            )
        }
    }
}
