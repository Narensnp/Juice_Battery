package com.juice.battery.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One logged battery value. AirPods log left / right / case as separate components. */
@Entity(
    tableName = "readings",
    indices = [Index(value = ["address", "timestamp"]), Index(value = ["timestamp"])]
)
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val address: String,
    val component: String,
    val level: Int,
    val charging: Boolean,
    val source: String,
    val timestamp: Long
) {
    companion object {
        const val MAIN = "main"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val CASE = "case"
    }
}

/** Every device Juice has seen, with its per-device settings and alert bookkeeping. */
@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val address: String,
    val name: String,
    val customName: String? = null,
    val type: String,
    val isAppleAudio: Boolean = false,
    val isFit3: Boolean = false,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    val lastLevel: Int? = null,
    val lastCharging: Boolean = false,
    val lastSource: String? = null,
    val lastReadingAt: Long? = null,
    /** null = use the default threshold from Settings. */
    val alertThreshold: Int? = null,
    val hidden: Boolean = false,
    /** See [com.juice.battery.data.model.ReminderMode]. */
    val reminderMode: Int = 0,
    /** Low alert already sent in the current discharge cycle. */
    val lowAlertSent: Boolean = false,
    /** Full alert already sent in the current charge cycle. */
    val fullAlertSent: Boolean = false,
    /** Timestamp of the "Just charged" event we already reminded about. */
    val reminderNotifiedFor: Long? = null
)

@Entity(tableName = "connection_events", indices = [Index(value = ["address", "timestamp"])])
data class ConnectionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val address: String,
    val name: String,
    val connected: Boolean,
    val timestamp: Long
)

/** A "Just charged" tap. The gaps between these teach Juice how long a charge lasts. */
@Entity(tableName = "charge_events", indices = [Index(value = ["address", "timestamp"])])
data class ChargeEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val address: String,
    val timestamp: Long
)
