package com.juice.battery.data

import com.juice.battery.data.db.ChargeEventEntity
import com.juice.battery.data.db.ReadingEntity
import kotlin.math.abs

/** Pure helpers for charge reminders and time-remaining estimates. */
object ReminderCalculator {

    const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * Learns the typical days between charges from the user's "Just charged" history
     * (median of the last 6 gaps between 0.5 and 60 days). Falls back to [defaultDays].
     */
    fun reminderInfo(events: List<ChargeEventEntity>, defaultDays: Int, now: Long): ReminderInfo {
        val sorted = events.sortedBy { it.timestamp }
        val gaps = sorted.zipWithNext { a, b -> (b.timestamp - a.timestamp).toDouble() / DAY_MS }
            .filter { it in 0.5..60.0 }
            .takeLast(6)
        val learned = gaps.isNotEmpty()
        val typical = if (learned) median(gaps) else defaultDays.toDouble().coerceAtLeast(1.0)
        val last = sorted.lastOrNull()?.timestamp
        val daysSince = last?.let { (now - it).toDouble() / DAY_MS }
        val likelyEmpty = last?.let { it + (typical * DAY_MS).toLong() }
        val remindAt = if (last != null && likelyEmpty != null) maxOf(last, likelyEmpty - DAY_MS) else null
        return ReminderInfo(
            lastChargedAt = last,
            typicalDays = typical,
            learned = learned,
            chargeCount = sorted.size,
            daysSinceCharge = daysSince,
            remindAt = remindAt,
            likelyEmptyAt = likelyEmpty
        )
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
    }

    /**
     * Estimates hours of battery left from the recent drain rate: a least-squares slope over
     * the readings since the device last stopped charging (at most the last 12 hours).
     * Returns null when there isn't enough discharge data.
     */
    fun hoursRemaining(readings: List<ReadingEntity>, currentLevel: Int?, charging: Boolean, now: Long): Double? {
        if (currentLevel == null || charging) return null
        val window = readings
            .filter { it.timestamp >= now - 12 * 60 * 60 * 1000L }
            .sortedBy { it.timestamp }
        // Only use the stretch after the last charging sample.
        val lastChargingIndex = window.indexOfLast { it.charging }
        val discharge = if (lastChargingIndex >= 0) window.drop(lastChargingIndex + 1) else window
        if (discharge.size < 3) return null
        val span = discharge.last().timestamp - discharge.first().timestamp
        if (span < 20 * 60 * 1000L) return null
        val t0 = discharge.first().timestamp
        val xs = discharge.map { (it.timestamp - t0).toDouble() / 3_600_000.0 }
        val ys = discharge.map { it.level.toDouble() }
        val n = xs.size
        val meanX = xs.average()
        val meanY = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in 0 until n) {
            num += (xs[i] - meanX) * (ys[i] - meanY)
            den += (xs[i] - meanX) * (xs[i] - meanX)
        }
        if (abs(den) < 1e-9) return null
        val slope = num / den // % per hour, negative while draining
        if (slope > -0.05) return null
        return (currentLevel / -slope).coerceAtMost(24.0 * 60)
    }
}
