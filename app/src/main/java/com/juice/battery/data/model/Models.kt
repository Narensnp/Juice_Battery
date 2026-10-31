package com.juice.battery.data.model

/** Where a battery reading came from. [label] is what the user sees on the source chip. */
enum class BatterySource(val label: String, val rank: Int) {
    /** Standard Bluetooth Battery Service (GATT 0x180F / 0x2A19). */
    OFFICIAL("Official", 3),

    /** Android's own (hidden) BluetoothDevice.getBatteryLevel() / BATTERY_LEVEL_CHANGED. */
    SYSTEM("System", 2),

    /** Decoded from Apple's Proximity Pairing BLE advertisement. */
    AIRPODS("AirPods broadcast", 1),

    /** The phone's own BatteryManager. */
    PHONE("Built-in", 4);

    companion object {
        fun fromName(name: String?): BatterySource? = entries.firstOrNull { it.name == name }
    }
}

enum class DeviceType(val label: String) {
    PHONE("Phone"),
    EARBUDS("Earbuds"),
    BAND("Fitness band"),
    KEYBOARD("Keyboard"),
    MOUSE("Mouse"),
    SPEAKER("Speaker"),
    CONTROLLER("Controller"),
    GENERIC("Bluetooth device");

    companion object {
        fun fromName(name: String?): DeviceType = entries.firstOrNull { it.name == name } ?: GENERIC
    }
}

/** A single battery value reported by one source for one device. */
data class SourceReading(
    val address: String,
    val level: Int,
    val charging: Boolean?,
    val source: BatterySource,
    val timestamp: Long
)

/** The phone's own battery, from ACTION_BATTERY_CHANGED. */
data class PhoneBattery(
    val level: Int,
    val charging: Boolean,
    val full: Boolean,
    val plugType: String?,
    val temperatureC: Float?,
    val timestamp: Long
)

enum class MonitoringMode(val label: String) {
    ALWAYS("Always"),
    CONNECTED_ONLY("Only when a device is connected");

    companion object {
        fun fromName(name: String?): MonitoringMode = entries.firstOrNull { it.name == name } ?: ALWAYS
    }
}

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System");

    companion object {
        fun fromName(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: DARK
    }
}

enum class TempUnit(val label: String) {
    CELSIUS("°C"),
    FAHRENHEIT("°F");

    companion object {
        fun fromName(name: String?): TempUnit? = entries.firstOrNull { it.name == name }
    }
}

/** Per-device charge reminder mode. AUTO turns reminders on for devices that don't share battery (e.g. Galaxy Fit3). */
enum class ReminderMode(val code: Int, val label: String) {
    AUTO(0, "Auto"),
    ON(1, "On"),
    OFF(2, "Off");

    companion object {
        fun fromCode(code: Int): ReminderMode = entries.firstOrNull { it.code == code } ?: AUTO
    }
}
