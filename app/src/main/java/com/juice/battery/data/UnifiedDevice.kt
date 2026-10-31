package com.juice.battery.data

import com.juice.battery.bluetooth.airpods.AirPodsState
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.DeviceType
import com.juice.battery.data.model.ReminderMode

enum class DeviceStatus {
    /** A battery level is available right now. */
    LIVE,

    /** Connected, sources are still being tried. */
    CHECKING,

    /** Connected, but no source produced a battery level. */
    NO_BATTERY_SHARED,

    /** Tracked with "Just charged" reminders instead of a live level. */
    REMINDER,

    /** Not connected; showing the last known value. */
    DISCONNECTED
}

data class ReminderInfo(
    val lastChargedAt: Long?,
    val typicalDays: Double,
    /** True when [typicalDays] was learned from the user's own charge history. */
    val learned: Boolean,
    val chargeCount: Int,
    val daysSinceCharge: Double?,
    /** When Juice will remind (a day before the battery is likely to run out). */
    val remindAt: Long?,
    val likelyEmptyAt: Long?
) {
    /** 0..1 how much of a typical charge has been used. */
    val usedFraction: Float?
        get() = daysSinceCharge?.let { (it / typicalDays).toFloat().coerceIn(0f, 1.2f) }
}

/** One card on the dashboard: a device with its best battery reading from all sources. */
data class UnifiedDevice(
    val key: String,
    val name: String,
    val originalName: String,
    val type: DeviceType,
    val connected: Boolean,
    val level: Int?,
    val charging: Boolean,
    val source: BatterySource?,
    val updatedAt: Long?,
    val lastSeen: Long?,
    val status: DeviceStatus,
    val airPods: AirPodsState? = null,
    /** AirPods broadcast heard recently even if the AirPods aren't connected to the phone. */
    val airPodsNearby: Boolean = false,
    val temperatureC: Float? = null,
    val plugType: String? = null,
    val reminder: ReminderInfo? = null,
    val reminderMode: ReminderMode = ReminderMode.AUTO,
    val isFit3: Boolean = false,
    val isPhone: Boolean = false,
    val alertThreshold: Int = 20,
    val customThreshold: Boolean = false,
    val hidden: Boolean = false,
    /** Set when every source was tried and none produced a value. */
    val noSourceWorks: Boolean = false
) {
    val isAirPods: Boolean get() = airPods != null
}

data class WidgetItem(
    val name: String,
    val kind: Kind,
    val level: Int?,
    val charging: Boolean,
    val left: Int? = null,
    val right: Int? = null,
    val case: Int? = null,
    val daysSinceCharge: Int? = null,
    val connected: Boolean = true
) {
    enum class Kind { LEVEL, AIRPODS, REMINDER, UNKNOWN }
}
