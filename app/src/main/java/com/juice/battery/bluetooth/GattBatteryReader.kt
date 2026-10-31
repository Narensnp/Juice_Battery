package com.juice.battery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import com.juice.battery.data.AttemptResult
import com.juice.battery.data.DiagnosticsStore
import com.juice.battery.data.model.BatterySource
import com.juice.battery.data.model.SourceReading
import com.juice.battery.util.Permissions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Source 1 — the official Bluetooth Battery Service (0x180F, Battery Level 0x2A19).
 *
 * Only used for Bluetooth LE devices that are already connected (or the Galaxy Fit3).
 * Juice opens its own GATT *client* on top of the existing link: Android reference-counts
 * GATT clients, so disconnecting/closing ours never drops the device's link to the phone
 * or its companion app (e.g. Galaxy Wearable).
 *
 * One device is handled at a time. Connections are closed as soon as the value is read,
 * unless the device supports notifications, in which case we stay subscribed until it
 * disconnects or monitoring stops.
 */
@SuppressLint("MissingPermission")
class GattBatteryReader(
    private val context: Context,
    private val scope: CoroutineScope,
    private val diagnostics: DiagnosticsStore
) {

    private val _readings = MutableStateFlow<Map<String, SourceReading>>(emptyMap())
    val readings: StateFlow<Map<String, SourceReading>> = _readings.asStateFlow()

    private val subscribed = ConcurrentHashMap<String, BluetoothGatt>()
    private val lastAttempt = ConcurrentHashMap<String, Long>()
    private val unsupported = ConcurrentHashMap.newKeySet<String>()
    private val queued = ConcurrentHashMap.newKeySet<String>()
    private val queue = Channel<BtDeviceInfo>(Channel.UNLIMITED)
    private val lock = Any()
    private var worker: Job? = null

    fun start() {
        synchronized(lock) {
            if (worker?.isActive == true) return
            worker = scope.launch {
                for (info in queue) {
                    queued.remove(info.address)
                    try {
                        runAttempt(info)
                    } catch (e: Exception) {
                        Log.w(TAG, "GATT attempt crashed for ${info.address}", e)
                        diagnostics.record(
                            info.address, info.name, BatterySource.OFFICIAL, AttemptResult.FAILED,
                            "Unexpected error: ${e.javaClass.simpleName}"
                        )
                    }
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            worker?.cancel()
            worker = null
        }
        // Drain anything still queued.
        while (true) {
            val item = queue.tryReceive().getOrNull() ?: break
            queued.remove(item.address)
        }
        subscribed.values.forEach { closeQuietly(it) }
        subscribed.clear()
        _readings.value = emptyMap()
    }

    /** Called whenever the connected-device list changes or on a periodic tick. */
    fun sync(devices: Collection<BtDeviceInfo>) {
        val now = System.currentTimeMillis()
        val connected = devices.associateBy { it.address }

        // Close subscriptions to devices that went away.
        for (address in subscribed.keys.toList()) {
            if (address !in connected) subscribed.remove(address)?.let { closeQuietly(it) }
        }
        _readings.update { current -> current.filterKeys { it in connected } }

        if (!Permissions.hasConnect(context)) return

        for (info in devices) {
            val reason = ineligibleReason(info)
            if (reason != null) {
                diagnostics.record(info.address, info.name, BatterySource.OFFICIAL, AttemptResult.SKIPPED, reason)
                continue
            }
            if (subscribed.containsKey(info.address)) continue
            if (info.address in unsupported) continue
            val last = lastAttempt[info.address] ?: 0L
            if (now - last < RETRY_AFTER_MS) continue
            if (queued.add(info.address)) {
                lastAttempt[info.address] = now
                diagnostics.record(
                    info.address, info.name, BatterySource.OFFICIAL, AttemptResult.PENDING,
                    "Waiting to read the Battery Service…"
                )
                queue.trySend(info)
            }
        }
    }

    /** A fresh connection: try again right away, even if the device had no Battery Service before. */
    fun forget(address: String) {
        lastAttempt.remove(address)
        unsupported.remove(address)
    }

    /** Manual refresh: re-read every eligible device that isn't streaming notifications. */
    fun forgetAll() {
        lastAttempt.clear()
    }

    private fun ineligibleReason(info: BtDeviceInfo): String? = when {
        info.isAppleAudio -> "AirPods/Beats don't expose the standard Battery Service; using other sources"
        info.isFit3 -> null // always try for the Galaxy Fit3
        info.viaGatt -> null
        info.transport == BluetoothDevice.DEVICE_TYPE_LE -> null
        else -> "Connected over Classic Bluetooth only; the LE Battery Service isn't reachable without opening a new link"
    }

    private suspend fun runAttempt(info: BtDeviceInfo) {
        val done = CompletableDeferred<Unit>()
        val callback = SessionCallback(info, done)
        diagnostics.record(
            info.address, info.name, BatterySource.OFFICIAL, AttemptResult.PENDING,
            "Connecting to read the Battery Service (0x180F)…"
        )
        val gatt: BluetoothGatt? = try {
            withContext(Dispatchers.Main) {
                info.device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            }
        } catch (e: SecurityException) {
            diagnostics.record(info.address, info.name, BatterySource.OFFICIAL, AttemptResult.FAILED, "Permission denied")
            return
        } catch (e: Exception) {
            diagnostics.record(
                info.address, info.name, BatterySource.OFFICIAL, AttemptResult.FAILED,
                "connectGatt failed: ${e.javaClass.simpleName}"
            )
            return
        }
        if (gatt == null) {
            diagnostics.record(info.address, info.name, BatterySource.OFFICIAL, AttemptResult.FAILED, "connectGatt returned null")
            return
        }
        callback.gatt = gatt
        val finished = withTimeoutOrNull(ATTEMPT_TIMEOUT_MS) { done.await() }
        if (finished == null) {
            callback.timedOut = true
            if (!callback.keepOpen) closeQuietly(gatt)
            val got = _readings.value[info.address]
            if (got != null) {
                diagnostics.record(
                    info.address, info.name, BatterySource.OFFICIAL, AttemptResult.WORKED,
                    "Battery Service: ${got.level}%"
                )
            } else {
                diagnostics.record(
                    info.address, info.name, BatterySource.OFFICIAL, AttemptResult.NO_DATA,
                    "Timed out after ${ATTEMPT_TIMEOUT_MS / 1000}s without a Battery Level value"
                )
            }
        }
    }

    private fun publish(info: BtDeviceInfo, level: Int) {
        val now = System.currentTimeMillis()
        _readings.update { it + (info.address to SourceReading(info.address, level, null, BatterySource.OFFICIAL, now)) }
    }

    private fun closeQuietly(gatt: BluetoothGatt) {
        try {
            gatt.disconnect()
        } catch (e: Exception) {
            // ignore
        }
        try {
            gatt.close()
        } catch (e: Exception) {
            // ignore
        }
    }

    private inner class SessionCallback(
        private val info: BtDeviceInfo,
        private val done: CompletableDeferred<Unit>
    ) : BluetoothGattCallback() {

        @Volatile
        var gatt: BluetoothGatt? = null

        @Volatile
        var keepOpen = false

        @Volatile
        var timedOut = false

        private fun finish(gatt: BluetoothGatt, result: AttemptResult, detail: String, close: Boolean) {
            diagnostics.record(info.address, info.name, BatterySource.OFFICIAL, result, detail)
            if (close) {
                keepOpen = false
                subscribed.remove(info.address, gatt)
                closeQuietly(gatt)
            }
            done.complete(Unit)
        }

        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            try {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (timedOut) {
                        closeQuietly(gatt)
                        return
                    }
                    if (!gatt.discoverServices()) {
                        finish(gatt, AttemptResult.FAILED, "Couldn't start service discovery", close = true)
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val wasSubscribed = subscribed.remove(info.address, gatt)
                    if (!done.isCompleted) {
                        finish(gatt, AttemptResult.NO_DATA, "Disconnected before the battery could be read (status $status)", close = true)
                    } else {
                        closeQuietly(gatt)
                        if (wasSubscribed) {
                            _readings.update { it - info.address }
                            // Allow a fresh attempt next time the device is seen.
                            lastAttempt.remove(info.address)
                        }
                    }
                }
            } catch (e: SecurityException) {
                finish(gatt, AttemptResult.FAILED, "Permission denied", close = true)
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            try {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    finish(gatt, AttemptResult.FAILED, "Service discovery failed (status $status)", close = true)
                    return
                }
                val characteristic = gatt.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
                if (characteristic == null) {
                    unsupported.add(info.address)
                    finish(
                        gatt, AttemptResult.NOT_SUPPORTED,
                        "The device doesn't expose the Battery Service (0x180F) to other apps", close = true
                    )
                    return
                }
                val props = characteristic.properties
                val canRead = props and BluetoothGattCharacteristic.PROPERTY_READ != 0
                val canNotify = props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                when {
                    canRead -> if (!gatt.readCharacteristic(characteristic)) {
                        if (!(canNotify && subscribe(gatt, characteristic))) {
                            finish(gatt, AttemptResult.FAILED, "Battery Level read was rejected", close = true)
                        }
                    }
                    canNotify -> if (!subscribe(gatt, characteristic)) {
                        finish(gatt, AttemptResult.FAILED, "Couldn't subscribe to Battery Level", close = true)
                    }
                    else -> finish(gatt, AttemptResult.NOT_SUPPORTED, "Battery Level can't be read or subscribed", close = true)
                }
            } catch (e: SecurityException) {
                finish(gatt, AttemptResult.FAILED, "Permission denied", close = true)
            }
        }

        // Android 13+
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleRead(gatt, characteristic, value, status)
        }

        // Android 10–12
        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            handleRead(gatt, characteristic, characteristic.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            handleNotification(characteristic, value)
        }

        @Deprecated("Deprecated in Java")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            handleNotification(characteristic, characteristic.value ?: ByteArray(0))
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid != CCCD) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                keepOpen = true
                subscribed[info.address] = gatt
                val level = _readings.value[info.address]?.level
                finish(
                    gatt, AttemptResult.WORKED,
                    if (level != null) "Battery Service: $level% · live updates on" else "Subscribed to Battery Level notifications",
                    close = false
                )
            } else {
                val hasValue = _readings.value[info.address] != null
                finish(
                    gatt,
                    if (hasValue) AttemptResult.WORKED else AttemptResult.FAILED,
                    if (hasValue) "Battery Service read OK (notifications refused, status $status)" else "Notification setup failed (status $status)",
                    close = true
                )
            }
        }

        private fun handleRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            try {
                if (characteristic.uuid != BATTERY_LEVEL) return
                if (status != BluetoothGatt.GATT_SUCCESS || value.isEmpty()) {
                    finish(
                        gatt, AttemptResult.FAILED,
                        "Battery Level read failed (status $status)" +
                            if (status == GATT_INSUFFICIENT_AUTHENTICATION || status == GATT_INSUFFICIENT_ENCRYPTION) " – the device requires pairing with its own app" else "",
                        close = true
                    )
                    return
                }
                val level = value[0].toInt() and 0xFF
                if (level !in 0..100) {
                    finish(gatt, AttemptResult.NO_DATA, "Battery Level out of range ($level)", close = true)
                    return
                }
                publish(info, level)
                val canNotify = characteristic.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
                if (canNotify && !timedOut && subscribe(gatt, characteristic)) {
                    // finish() happens in onDescriptorWrite
                    return
                }
                finish(gatt, AttemptResult.WORKED, "Battery Service: $level%", close = true)
            } catch (e: SecurityException) {
                finish(gatt, AttemptResult.FAILED, "Permission denied", close = true)
            }
        }

        private fun handleNotification(characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid != BATTERY_LEVEL || value.isEmpty()) return
            val level = value[0].toInt() and 0xFF
            if (level in 0..100) {
                publish(info, level)
                diagnostics.record(
                    info.address, info.name, BatterySource.OFFICIAL, AttemptResult.WORKED,
                    "Battery Service: $level% · live updates on"
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun subscribe(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic): Boolean {
        return try {
            if (!gatt.setCharacteristicNotification(characteristic, true)) return false
            val descriptor = characteristic.getDescriptor(CCCD) ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                gatt.writeDescriptor(descriptor)
            }
        } catch (e: SecurityException) {
            false
        }
    }

    companion object {
        private const val TAG = "GattBatteryReader"
        val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val GATT_INSUFFICIENT_AUTHENTICATION = 0x05
        private const val GATT_INSUFFICIENT_ENCRYPTION = 0x0F
        private const val ATTEMPT_TIMEOUT_MS = 20_000L
        private const val RETRY_AFTER_MS = 30 * 60_000L
    }
}
