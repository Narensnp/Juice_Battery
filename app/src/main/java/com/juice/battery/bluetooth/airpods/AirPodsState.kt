package com.juice.battery.bluetooth.airpods

/** One earbud. [level] keeps the last known value; [updatedAt] says when it was last reported. */
data class PodState(
    val level: Int?,
    val charging: Boolean,
    val inEar: Boolean,
    val updatedAt: Long?
)

/** The charging case. Its battery usually only updates while the lid is open. */
data class CaseState(
    val level: Int?,
    val charging: Boolean,
    val updatedAt: Long?
)

/** Merged, last-known state of "my AirPods", built from accepted broadcasts. */
data class AirPodsState(
    val modelId: Int,
    val model: AirPodsModel,
    val left: PodState,
    val right: PodState,
    val case: CaseState,
    val lidOpen: Boolean?,
    val rssi: Int,
    val lastBroadcastAt: Long
) {
    val single: Boolean get() = model.single

    /** Lowest pod level — the number that matters for "will my music stop?". */
    val podsLevel: Int?
        get() = if (single) left.level else listOfNotNull(left.level, right.level).minOrNull()

    val overallLevel: Int? get() = podsLevel ?: case.level

    val anyPodCharging: Boolean get() = left.charging || right.charging

    val displayName: String get() = model.displayName

    fun isFresh(now: Long, maxAgeMs: Long): Boolean = now - lastBroadcastAt <= maxAgeMs
}
