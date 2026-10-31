package com.juice.battery.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.juice.battery.data.DiagnosticsStore
import com.juice.battery.data.model.DeviceType
import com.juice.battery.util.Permissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

enum class AdapterState { UNAVAILABLE, OFF, TURNING_ON, ON, TURNING_OFF }

/** A Bluetooth device that is currently connected to the phone. */
data class BtDeviceInfo(
    val address: String,
    val name: String,
    val type: DeviceType,
    /** BluetoothDevice.DEVICE_TYPE_CLASSIC / LE / DUAL / UNKNOWN */
    val transport: Int,
    val bonded: Boolean,
    /** The device currently has a GATT (Bluetooth LE) link, possibly opened by another app. */
    val viaGatt: Boolean,
    val isAppleAudio: Boolean,
    val isFit3: Boolean,
    val device: BluetoothDevice
)

data class ConnectionChange(
    val address: String,
    val name: String,
    val type: DeviceType,
    val connected: Boolean,
    val timestamp: Long
)

/**
 * Tracks the adapter state and which devices are connected, using only public APIs where
 * possible (profile proxies, GATT connection list, ACL broadcasts) plus a reflective
 * BluetoothDevice.isConnected() as a best-effort extra.
 */
@SuppressLint("MissingPermission")
class BluetoothCenter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val diagnostics: DiagnosticsStore
) {

    private val manager: BluetoothManager? = context.getSystemService(BluetoothManager::class.java)
    val adapter: BluetoothAdapter? get() = manager?.adapter

    private val _adapterState = MutableStateFlow(readAdapterState())
    val adapterState: StateFlow<AdapterState> = _adapterState.asStateFlow()

    private val _connected = MutableStateFlow<Map<String, BtDeviceInfo>>(emptyMap())
    val connected: StateFlow<Map<String, BtDeviceInfo>> = _connected.asStateFlow()

    private val _events = MutableSharedFlow<ConnectionChange>(extraBufferCapacity = 64)
    val events: SharedFlow<ConnectionChange> = _events.asSharedFlow()

    private val aclConnected = ConcurrentHashMap<String, Long>()
    private val proxies = ConcurrentHashMap<Int, BluetoothProfile>()
    private val lock = Any()
    private var running = false
    private var refreshJob: Job? = null
    private var isConnectedMethod: Method? = null
    private var isConnectedUnavailable = false

    private val profileIds: List<Int> = buildList {
        add(BluetoothProfile.A2DP)
        add(BluetoothProfile.HEADSET)
        add(BluetoothProfile.HEARING_AID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(BluetoothProfile.LE_AUDIO)
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            proxies[profile] = proxy
            requestRefresh()
        }

        override fun onServiceDisconnected(profile: Int) {
            proxies.remove(profile)
            requestRefresh()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            try {
                when (intent.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val state = readAdapterState()
                        _adapterState.value = state
                        if (state == AdapterState.ON) openProxies()
                        if (state == AdapterState.OFF || state == AdapterState.TURNING_OFF) {
                            aclConnected.clear()
                            closeProxies()
                        }
                        requestRefresh()
                    }

                    BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        val device = IntentCompat.getParcelableExtra(
                            intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java
                        ) ?: return
                        val connected = intent.action == BluetoothDevice.ACTION_ACL_CONNECTED
                        val now = System.currentTimeMillis()
                        if (connected) aclConnected[device.address] = now else aclConnected.remove(device.address)
                        val name = displayName(device)
                        if (name != null || isBonded(device)) {
                            _events.tryEmit(
                                ConnectionChange(
                                    address = device.address,
                                    name = name ?: device.address,
                                    type = classify(device, name),
                                    connected = connected,
                                    timestamp = now
                                )
                            )
                        }
                        requestRefresh()
                    }

                    BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                    BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                    BluetoothDevice.ACTION_NAME_CHANGED -> requestRefresh()
                }
            } catch (e: Exception) {
                Log.w(TAG, "receiver failed", e)
            }
        }
    }

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
        }
        _adapterState.value = readAdapterState()
        try {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_NAME_CHANGED)
            }
            // These are protected system broadcasts sent by the Bluetooth stack (a separate app),
            // so the receiver must be exported to receive them.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        } catch (e: Exception) {
            Log.w(TAG, "registerReceiver failed", e)
        }
        openProxies()
        refreshNow()
    }

    fun stop() {
        synchronized(lock) {
            if (!running) return
            running = false
            refreshJob?.cancel()
            refreshJob = null
        }
        try {
            context.unregisterReceiver(receiver)
        } catch (e: Exception) {
            // Not registered.
        }
        closeProxies()
    }

    /** Called when Bluetooth permissions were just granted while monitoring is running. */
    fun onPermissionsChanged() {
        synchronized(lock) { if (!running) return }
        openProxies()
        refreshNow()
    }

    private fun openProxies() {
        val adapter = adapter ?: return
        if (!adapter.isEnabled || !Permissions.hasConnect(context)) return
        for (profile in profileIds) {
            if (proxies.containsKey(profile)) continue
            try {
                adapter.getProfileProxy(context, serviceListener, profile)
            } catch (e: Exception) {
                Log.w(TAG, "getProfileProxy($profile) failed", e)
            }
        }
    }

    private fun closeProxies() {
        val adapter = adapter
        for ((profile, proxy) in proxies) {
            try {
                adapter?.closeProfileProxy(profile, proxy)
            } catch (e: Exception) {
                Log.w(TAG, "closeProfileProxy failed", e)
            }
        }
        proxies.clear()
    }

    /** Debounced refresh of the connected-device list. */
    fun requestRefresh() {
        synchronized(lock) {
            if (!running) return
            refreshJob?.cancel()
            refreshJob = scope.launch {
                delay(500)
                refreshNow()
            }
        }
    }

    fun refreshNow() {
        _adapterState.value = readAdapterState()
        val adapter = adapter
        if (adapter == null || !adapter.isEnabled || !Permissions.hasConnect(context)) {
            _connected.value = emptyMap()
            return
        }
        try {
            val candidates = LinkedHashMap<String, BluetoothDevice>()
            val connectedSet = HashSet<String>()

            val bonded = try {
                adapter.bondedDevices.orEmpty()
            } catch (e: SecurityException) {
                emptySet()
            }
            bonded.forEach { candidates[it.address] = it }

            val gattDevices = try {
                manager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
            val gattAddresses = gattDevices.map { it.address }.toSet()
            gattDevices.forEach { candidates.putIfAbsent(it.address, it) }

            for (proxy in proxies.values) {
                try {
                    proxy.connectedDevices.forEach {
                        candidates.putIfAbsent(it.address, it)
                        connectedSet.add(it.address)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "proxy.connectedDevices failed", e)
                }
            }

            val bondedAddresses = bonded.map { it.address }.toSet()
            val result = LinkedHashMap<String, BtDeviceInfo>()
            for ((address, device) in candidates) {
                val reflective = reflectIsConnected(device)
                val isConnected = address in connectedSet ||
                    address in gattAddresses ||
                    reflective == true ||
                    (reflective == null && aclConnected.containsKey(address))
                if (!isConnected) continue
                val name = displayName(device)
                val isBonded = address in bondedAddresses
                // Skip anonymous LE links (beacons, trackers) that aren't paired and have no name.
                if (!isBonded && name == null) continue
                val label = name ?: address
                result[address] = BtDeviceInfo(
                    address = address,
                    name = label,
                    type = classify(device, name),
                    transport = safeType(device),
                    bonded = isBonded,
                    viaGatt = address in gattAddresses,
                    isAppleAudio = DeviceClassifier.isAppleAudio(name),
                    isFit3 = DeviceClassifier.isGalaxyFit3(name),
                    device = device
                )
            }
            _connected.value = result
        } catch (e: SecurityException) {
            _connected.value = emptyMap()
        } catch (e: Exception) {
            Log.w(TAG, "refresh failed", e)
        }
    }

    /** Bonded devices, for showing "last seen" cards of paired devices. */
    fun bondedDevices(): List<BluetoothDevice> = try {
        if (Permissions.hasConnect(context)) adapter?.bondedDevices?.toList().orEmpty() else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun readAdapterState(): AdapterState {
        val adapter = manager?.adapter ?: return AdapterState.UNAVAILABLE
        return try {
            when (adapter.state) {
                BluetoothAdapter.STATE_ON -> AdapterState.ON
                BluetoothAdapter.STATE_TURNING_ON -> AdapterState.TURNING_ON
                BluetoothAdapter.STATE_TURNING_OFF -> AdapterState.TURNING_OFF
                else -> AdapterState.OFF
            }
        } catch (e: Exception) {
            AdapterState.UNAVAILABLE
        }
    }

    private fun reflectIsConnected(device: BluetoothDevice): Boolean? {
        if (isConnectedUnavailable) return null
        return try {
            val method = isConnectedMethod ?: BluetoothDevice::class.java.getMethod("isConnected").also {
                isConnectedMethod = it
            }
            method.invoke(device) as? Boolean
        } catch (e: Exception) {
            isConnectedUnavailable = true
            diagnostics.noteOnce(
                "isConnected",
                "BluetoothDevice.isConnected() isn't available (${e.javaClass.simpleName}); using profile and ACL events instead."
            )
            null
        }
    }

    private fun displayName(device: BluetoothDevice): String? = try {
        val alias = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) device.alias else null
        (alias ?: device.name)?.takeIf { it.isNotBlank() }
    } catch (e: SecurityException) {
        null
    }

    private fun isBonded(device: BluetoothDevice): Boolean = try {
        device.bondState == BluetoothDevice.BOND_BONDED
    } catch (e: SecurityException) {
        false
    }

    private fun safeType(device: BluetoothDevice): Int = try {
        device.type
    } catch (e: SecurityException) {
        BluetoothDevice.DEVICE_TYPE_UNKNOWN
    }

    private fun classify(device: BluetoothDevice, name: String?): DeviceType {
        val cls = try {
            device.bluetoothClass
        } catch (e: SecurityException) {
            null
        }
        return DeviceClassifier.classify(name, cls?.majorDeviceClass, cls?.deviceClass)
    }

    companion object {
        private const val TAG = "BluetoothCenter"
    }
}
