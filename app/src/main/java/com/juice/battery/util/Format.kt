package com.juice.battery.util

import com.juice.battery.data.model.TempUnit
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

object Format {

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault())

    private val dayTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault())

    private val dayFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE d", Locale.getDefault()).withZone(ZoneId.systemDefault())

    fun clock(ts: Long): String = timeFormatter.format(Instant.ofEpochMilli(ts))

    fun dayTime(ts: Long): String = dayTimeFormatter.format(Instant.ofEpochMilli(ts))

    fun day(ts: Long): String = dayFormatter.format(Instant.ofEpochMilli(ts))

    /** "just now", "5 min ago", "3 h ago", "2 days ago" */
    fun ago(ts: Long?, now: Long = System.currentTimeMillis()): String {
        if (ts == null || ts <= 0L) return "never"
        val diff = (now - ts).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            minutes < 2 * 24 * 60 -> "yesterday"
            else -> "${minutes / (24 * 60)} days ago"
        }
    }

    /** "5 h 20 min", "2 days 3 h", "45 min" */
    fun duration(hours: Double): String {
        val totalMinutes = (hours * 60).roundToInt().coerceAtLeast(0)
        val days = totalMinutes / (24 * 60)
        val h = (totalMinutes % (24 * 60)) / 60
        val m = totalMinutes % 60
        return when {
            days > 0 -> "$days ${if (days == 1) "day" else "days"}" + if (h > 0) " $h h" else ""
            h > 0 -> "$h h" + if (m > 0) " $m min" else ""
            else -> "$m min"
        }
    }

    fun temperature(celsius: Float?, unit: TempUnit): String {
        if (celsius == null) return "—"
        return when (unit) {
            TempUnit.CELSIUS -> String.format(Locale.getDefault(), "%.1f °C", celsius)
            TempUnit.FAHRENHEIT -> String.format(Locale.getDefault(), "%.1f °F", celsius * 9f / 5f + 32f)
        }
    }

    fun days(value: Double): String {
        val rounded = value.roundToInt()
        return if (rounded == 1) "1 day" else "$rounded days"
    }

    fun percent(level: Int?): String = level?.let { "$it%" } ?: "—"
}
