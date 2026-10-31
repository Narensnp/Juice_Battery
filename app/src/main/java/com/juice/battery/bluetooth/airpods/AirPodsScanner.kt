package com.juice.battery.bluetooth.airpods

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.juice.battery.data.DiagnosticsStore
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

/**
 * Source 3 — listens for Apple Proximity Pairing advertisements and keeps the last known
 * left / right / case battery of "my AirPods".
 *
 * Other people's AirPods are filtered out by:
 *  - a minimum signal strength (RSSI threshold, adjustable in Settings),
 *  - a relaxed threshold only while my AirPods are connected to this phone,
 *  - the model the user picked during onboarding,
 *  - preferring the strongest broadcast when two different sets are heard at once.
 */
@SuppressLint("MissingPermission")
class AirPodsScanner(
    private val context: Context,
    private val scope: CoroutineScope,
    private val diagnostics: DiagnosticsStore
) {

    data class Config(
        val rssiThreshold: Int = -65,
        val modelKey: String = AirPodsModel.KEY_ANY,
        val myAirPodsConnected: Boolean = false
    )

    private val prefs: SharedPreferences =
        context.getSharedPreferences("airpods_state", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadPersisted())
    val state: StateFlow<AirPodsState?> = _state.asStateFlow()

    private val _caseOpened = MutableSharedFlow<AirPodsState>(extraBufferCapacity = 4)
    val caseOpened: SharedFlow<AirPodsState> = _caseOpened.asSharedFlow()

    @Volatile
    private var config = Config()

    private val lock = Any()
    private var activeMode: Int? = null
    private var desiredMode: Int? = null
    private var applyJob: Job? = null
    private var lastStartAt = 0L
    private var lastPopupAt = 0L
    private var lastPersistAt = 0L

    private val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handle(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handle(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            synchronized(lock) { activeMode = null }
            val reason = when (errorCode) {
                ScanCallback.SCAN_FAILED_ALREADY_STARTED -> "already started"
                ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED -> "app registration failed"
                ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED -> "BLE scanning not supported"
                ScanCallback.SCAN_FAILED_INTERNAL_ERROR -> "internal Bluetooth error"
                else -> "error $errorCode"
            }
            diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "Scan failed: $reason") }
        }
    }

    fun updateConfig(newConfig: Config) {
        config = newConfig
    }

    /**
     * Turns scanning on/off. Low-latency while the app is on screen, low-power in the background.
     * Changes are debounced and spaced out because Android blocks apps that start scans
     * more than five times in 30 seconds.
     */
    fun setScanning(enabled: Boolean, lowLatency: Boolean) {
        val desired = when {
            !enabled -> null
            lowLatency -> ScanSettings.SCAN_MODE_LOW_LATENCY
            else -> ScanSettings.SCAN_MODE_LOW_POWER
        }
        synchronized(lock) {
            desiredMode = desired
            applyJob?.cancel()
            if (desired == activeMode) return
            applyJob = scope.launch {
                delay(700)
                val sinceStart = System.currentTimeMillis() - lastStartAt
                if (desired != null && sinceStart < MIN_RESTART_GAP_MS) {
                    delay(MIN_RESTART_GAP_MS - sinceStart)
                }
                synchronized(lock) { applyLocked(desiredMode) }
            }
        }
    }

    /** Stops immediately (used when monitoring stops). */
    fun stopNow() {
        synchronized(lock) {
            applyJob?.cancel()
            desiredMode = null
            applyLocked(null)
        }
    }

    private fun applyLocked(mode: Int?) {
        if (mode == activeMode) return
        stopScanLocked()
        if (mode != null) startScanLocked(mode)
    }

    private fun startScanLocked(mode: Int) {
        try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "Bluetooth is off") }
                return
            }
            if (!Permissions.hasScan(context)) {
                diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "Scan permission not granted") }
                return
            }
            val scanner = adapter.bluetoothLeScanner
            if (scanner == null) {
                diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "BLE scanner unavailable") }
                return
            }
            val filter = ScanFilter.Builder()
                .setManufacturerData(
                    AirPodsDecoder.APPLE_COMPANY_ID,
                    byteArrayOf(AirPodsDecoder.PROXIMITY_PAIRING_TYPE.toByte()),
                    byteArrayOf(0xFF.toByte())
                )
                .build()
            val settings = ScanSettings.Builder()
                .setScanMode(mode)
                .build()
            scanner.startScan(listOf(filter), settings, callback)
            activeMode = mode
            val now = System.currentTimeMillis()
            lastStartAt = now
            val modeLabel = if (mode == ScanSettings.SCAN_MODE_LOW_LATENCY) "Low latency (app open)" else "Low power (background)"
            diagnostics.updateScan { it.copy(scanning = true, mode = modeLabel, lastScanStart = now, error = null) }
        } catch (e: SecurityException) {
            activeMode = null
            diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "Permission denied: ${e.message}") }
        } catch (e: Exception) {
            activeMode = null
            Log.w(TAG, "startScan failed", e)
            diagnostics.updateScan { it.copy(scanning = false, mode = "Off", error = "Couldn't start scan: ${e.message}") }
        }
    }

    private fun stopScanLocked() {
        if (activeMode == null) return
        try {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter != null && adapter.isEnabled) {
                adapter.bluetoothLeScanner?.stopScan(callback)
            }
        } catch (e: Exception) {
            Log.w(TAG, "stopScan failed", e)
        }
        activeMode = null
        diagnostics.updateScan { it.copy(scanning = false, mode = "Off") }
    }

    private fun handle(result: ScanResult) {
        try {
            val data = result.scanRecord?.getManufacturerSpecificData(AirPodsDecoder.APPLE_COMPANY_ID) ?: return
            val now = System.currentTimeMillis()
            val broadcast = AirPodsDecoder.decode(data, result.rssi, now) ?: return
            val cfg = config
            diagnostics.updateScan {
                it.copy(lastResultAt = now, lastRssi = broadcast.rssi, lastModel = broadcast.model.displayName)
            }

            val rejection = rejectionReason(broadcast, cfg, now)
            if (rejection != null) {
                diagnostics.updateScan { it.copy(lastDecision = "Ignored: $rejection", rejectedCount = it.rejectedCount + 1) }
                return
            }
            accept(broadcast, cfg, now)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to handle advertisement", e)
        }
    }

    private fun rejectionReason(b: AirPodsBroadcast, cfg: Config, now: Long): String? {
        if (cfg.modelKey == AirPodsModel.KEY_NONE) return "AirPods turned off in Settings"
        if (cfg.modelKey != AirPodsModel.KEY_ANY) {
            val wanted = AirPodsModel.fromKey(cfg.modelKey)
            // Unknown model IDs are allowed through so brand-new models still work.
            if (wanted != null && b.model != AirPodsModel.UNKNOWN && b.model != wanted) {
                return "different model (${b.model.displayName})"
            }
        }
        val threshold = if (cfg.myAirPodsConnected) cfg.rssiThreshold - CONNECTED_RSSI_BONUS else cfg.rssiThreshold
        if (b.rssi < threshold) return "too far away (${b.rssi} dBm, need ≥ $threshold dBm)"
        val previous = _state.value
        if (previous != null && now - previous.lastBroadcastAt < 5_000L && previous.rssi - b.rssi > 10 &&
            !sameReadings(previous, b)
        ) {
            return "weaker than the AirPods right next to you (${b.rssi} dBm)"
        }
        return null
    }

    private fun sameReadings(state: AirPodsState, b: AirPodsBroadcast): Boolean =
        state.modelId == b.modelId &&
            (b.leftLevel == null || b.leftLevel == state.left.level) &&
            (b.rightLevel == null || b.rightLevel == state.right.level)

    private fun accept(b: AirPodsBroadcast, cfg: Config, now: Long) {
        val previous = _state.value
        val carry = previous != null && previous.modelId == b.modelId

        fun pod(level: Int?, charging: Boolean, inEar: Boolean, old: PodState?): PodState =
            if (level != null) PodState(level, charging, inEar, now)
            else PodState(old?.level, old?.charging ?: false, inEar, old?.updatedAt)

        val left = pod(b.leftLevel, b.leftCharging, b.leftInEar, if (carry) previous?.left else null)
        val right = pod(b.rightLevel, b.rightCharging, b.rightInEar, if (carry) previous?.right else null)
        val oldCase = if (carry) previous?.case else null
        val case = if (b.caseLevel != null) {
            CaseState(b.caseLevel, b.caseCharging, now)
        } else {
            CaseState(oldCase?.level, oldCase?.charging ?: false, oldCase?.updatedAt)
        }
        val newState = AirPodsState(
            modelId = b.modelId,
            model = b.model,
            left = left,
            right = right,
            case = case,
            lidOpen = b.lidOpen,
            rssi = b.rssi,
            lastBroadcastAt = now
        )
        _state.value = newState
        diagnostics.updateScan {
            it.copy(lastDecision = "Accepted (${b.rssi} dBm)", lastAcceptedAt = now, acceptedCount = it.acceptedCount + 1)
        }

        // Case-open popup: the case starts advertising when its lid opens, so a broadcast with
        // the lid open after a quiet gap (or right after a "closed" broadcast) means "just opened".
        if (!b.model.single && b.lidOpen != false) {
            val gap = previous == null || now - previous.lastBroadcastAt > 30_000L || previous.modelId != b.modelId
            val justOpened = gap || previous?.lidOpen == false
            val podsInCase = !(b.leftInEar && b.rightInEar)
            if (justOpened && podsInCase && b.rssi >= cfg.rssiThreshold && now - lastPopupAt > POPUP_COOLDOWN_MS) {
                lastPopupAt = now
                _caseOpened.tryEmit(newState)
            }
        }

        val changed = previous == null || previous.left.level != left.level || previous.right.level != right.level ||
            previous.case.level != case.level || previous.left.charging != left.charging ||
            previous.right.charging != right.charging || previous.case.charging != case.charging
        if (changed || now - lastPersistAt > 60_000L) {
            lastPersistAt = now
            persist(newState)
        }
    }

    private fun persist(s: AirPodsState) {
        try {
            prefs.edit()
                .putInt("modelId", s.modelId)
                .putInt("left", s.left.level ?: -1)
                .putBoolean("leftCharging", s.left.charging)
                .putLong("leftAt", s.left.updatedAt ?: 0L)
                .putInt("right", s.right.level ?: -1)
                .putBoolean("rightCharging", s.right.charging)
                .putLong("rightAt", s.right.updatedAt ?: 0L)
                .putInt("case", s.case.level ?: -1)
                .putBoolean("caseCharging", s.case.charging)
                .putLong("caseAt", s.case.updatedAt ?: 0L)
                .putInt("rssi", s.rssi)
                .putLong("lastBroadcastAt", s.lastBroadcastAt)
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "persist failed", e)
        }
    }

    private fun loadPersisted(): AirPodsState? = readPersisted(context)

    /** Clears the remembered AirPods (e.g. after changing the model in Settings). */
    fun forget() {
        _state.value = null
        try {
            prefs.edit().clear().apply()
        } catch (e: Exception) {
            Log.w(TAG, "forget failed", e)
        }
    }

    companion object {
        private const val TAG = "AirPodsScanner"
        private const val MIN_RESTART_GAP_MS = 6_500L
        private const val POPUP_COOLDOWN_MS = 90_000L

        /** How many dB weaker a broadcast may be while my AirPods are connected to the phone. */
        private const val CONNECTED_RSSI_BONUS = 12

        /** Reads the persisted state without a running scanner (used by the widget). */
        fun readPersisted(context: Context): AirPodsState? {
            val prefs = context.getSharedPreferences("airpods_state", Context.MODE_PRIVATE)
            if (!prefs.contains("modelId")) return null
            return try {
                val modelId = prefs.getInt("modelId", 0)
                fun level(key: String): Int? = prefs.getInt(key, -1).takeIf { it in 0..100 }
                fun time(key: String): Long? = prefs.getLong(key, 0L).takeIf { it > 0L }
                AirPodsState(
                    modelId = modelId,
                    model = AirPodsModel.fromId(modelId),
                    left = PodState(level("left"), prefs.getBoolean("leftCharging", false), false, time("leftAt")),
                    right = PodState(level("right"), prefs.getBoolean("rightCharging", false), false, time("rightAt")),
                    case = CaseState(level("case"), prefs.getBoolean("caseCharging", false), time("caseAt")),
                    lidOpen = null,
                    rssi = prefs.getInt("rssi", -100),
                    lastBroadcastAt = prefs.getLong("lastBroadcastAt", 0L)
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}
