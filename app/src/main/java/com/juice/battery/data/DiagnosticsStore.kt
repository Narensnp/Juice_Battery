package com.juice.battery.data

import com.juice.battery.data.model.BatterySource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

enum class AttemptResult(val label: String) {
    PENDING("Checking…"),
    WORKED("Works"),
    NO_DATA("No data"),
    NOT_SUPPORTED("Not supported"),
    FAILED("Failed"),
    SKIPPED("Not applicable");

    /** True when this source finished and did not produce a battery level. */
    val isNegative: Boolean get() = this == NO_DATA || this == NOT_SUPPORTED || this == FAILED || this == SKIPPED
}

data class SourceAttempt(
    val source: BatterySource,
    val result: AttemptResult,
    val detail: String,
    val timestamp: Long
)

data class DeviceDiagnostics(
    val address: String,
    val name: String,
    val attempts: Map<BatterySource, SourceAttempt>
)

data class DiagNote(val key: String, val message: String, val timestamp: Long)

data class ScanInfo(
    val scanning: Boolean = false,
    val mode: String = "Off",
    val lastScanStart: Long? = null,
    val lastResultAt: Long? = null,
    val lastAcceptedAt: Long? = null,
    val lastRssi: Int? = null,
    val lastModel: String? = null,
    val lastDecision: String? = null,
    val acceptedCount: Int = 0,
    val rejectedCount: Int = 0,
    val error: String? = null
)

/**
 * In-memory record of which battery sources were tried for each device and how they went.
 * Shown on the Diagnostics screen (e.g. to find out whether a Galaxy Fit3 shares its battery).
 */
class DiagnosticsStore {

    private val _devices = MutableStateFlow<Map<String, DeviceDiagnostics>>(emptyMap())
    val devices: StateFlow<Map<String, DeviceDiagnostics>> = _devices.asStateFlow()

    private val _notes = MutableStateFlow<List<DiagNote>>(emptyList())
    val notes: StateFlow<List<DiagNote>> = _notes.asStateFlow()

    private val _scan = MutableStateFlow(ScanInfo())
    val scan: StateFlow<ScanInfo> = _scan.asStateFlow()

    private val noted = ConcurrentHashMap.newKeySet<String>()

    fun record(address: String, name: String, source: BatterySource, result: AttemptResult, detail: String) {
        val now = System.currentTimeMillis()
        _devices.update { current ->
            val existing = current[address]
            val previous = existing?.attempts?.get(source)
            // Avoid churning the flow when nothing meaningful changed.
            if (previous != null && previous.result == result && previous.detail == detail &&
                now - previous.timestamp < 60_000L && existing?.name == name
            ) {
                return@update current
            }
            val attempts = (existing?.attempts ?: emptyMap()) + (source to SourceAttempt(source, result, detail, now))
            current + (address to DeviceDiagnostics(address, name, attempts))
        }
    }

    fun attemptsFor(address: String): Map<BatterySource, SourceAttempt> =
        _devices.value[address]?.attempts ?: emptyMap()

    /** Records a global note once per process (e.g. "hidden API blocked"). */
    fun noteOnce(key: String, message: String) {
        if (!noted.add(key)) return
        _notes.update { (it + DiagNote(key, message, System.currentTimeMillis())).takeLast(20) }
    }

    fun updateScan(transform: (ScanInfo) -> ScanInfo) {
        _scan.update(transform)
    }
}
