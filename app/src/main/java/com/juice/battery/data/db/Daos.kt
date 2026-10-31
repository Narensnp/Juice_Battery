package com.juice.battery.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingDao {
    @Insert
    suspend fun insert(reading: ReadingEntity)

    @Insert
    suspend fun insertAll(readings: List<ReadingEntity>)

    @Query("SELECT * FROM readings WHERE address = :address AND timestamp >= :since ORDER BY timestamp ASC")
    fun observeSince(address: String, since: Long): Flow<List<ReadingEntity>>

    @Query("SELECT * FROM readings WHERE address = :address AND timestamp >= :since ORDER BY timestamp ASC")
    suspend fun since(address: String, since: Long): List<ReadingEntity>

    @Query("SELECT * FROM readings ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ReadingEntity>>

    @Query("DELETE FROM readings WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int
}

@Dao
interface DeviceDao {
    @Query("SELECT * FROM devices")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices")
    suspend fun all(): List<DeviceEntity>

    @Query("SELECT * FROM devices WHERE address = :address")
    suspend fun get(address: String): DeviceEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(device: DeviceEntity): Long

    @Query(
        "UPDATE devices SET name = :name, type = :type, isAppleAudio = :isAppleAudio, isFit3 = :isFit3, " +
            "lastSeen = :lastSeen WHERE address = :address"
    )
    suspend fun updatePresence(
        address: String,
        name: String,
        type: String,
        isAppleAudio: Boolean,
        isFit3: Boolean,
        lastSeen: Long
    )

    @Query(
        "UPDATE devices SET lastLevel = :level, lastCharging = :charging, lastSource = :source, " +
            "lastReadingAt = :at WHERE address = :address"
    )
    suspend fun updateLastReading(address: String, level: Int, charging: Boolean, source: String, at: Long)

    @Query("UPDATE devices SET lastSeen = :lastSeen WHERE address = :address")
    suspend fun updateLastSeen(address: String, lastSeen: Long)

    @Query("UPDATE devices SET customName = :customName WHERE address = :address")
    suspend fun setCustomName(address: String, customName: String?)

    @Query("UPDATE devices SET alertThreshold = :threshold WHERE address = :address")
    suspend fun setAlertThreshold(address: String, threshold: Int?)

    @Query("UPDATE devices SET hidden = :hidden WHERE address = :address")
    suspend fun setHidden(address: String, hidden: Boolean)

    @Query("UPDATE devices SET reminderMode = :mode WHERE address = :address")
    suspend fun setReminderMode(address: String, mode: Int)

    @Query("UPDATE devices SET lowAlertSent = :sent WHERE address = :address")
    suspend fun setLowAlertSent(address: String, sent: Boolean)

    @Query("UPDATE devices SET fullAlertSent = :sent WHERE address = :address")
    suspend fun setFullAlertSent(address: String, sent: Boolean)

    @Query("UPDATE devices SET reminderNotifiedFor = :chargeAt WHERE address = :address")
    suspend fun setReminderNotifiedFor(address: String, chargeAt: Long?)

    @Query("DELETE FROM devices WHERE address = :address")
    suspend fun delete(address: String)
}

@Dao
interface ConnectionEventDao {
    @Insert
    suspend fun insert(event: ConnectionEventEntity)

    @Query("SELECT * FROM connection_events WHERE address = :address ORDER BY timestamp DESC LIMIT :limit")
    fun observeFor(address: String, limit: Int): Flow<List<ConnectionEventEntity>>

    @Query("DELETE FROM connection_events WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int
}

@Dao
interface ChargeEventDao {
    @Insert
    suspend fun insert(event: ChargeEventEntity): Long

    @Query("SELECT * FROM charge_events ORDER BY timestamp ASC")
    fun observeAll(): Flow<List<ChargeEventEntity>>

    @Query("SELECT * FROM charge_events ORDER BY timestamp ASC")
    suspend fun all(): List<ChargeEventEntity>

    @Query("SELECT * FROM charge_events WHERE address = :address ORDER BY timestamp ASC")
    suspend fun forAddress(address: String): List<ChargeEventEntity>

    @Query("DELETE FROM charge_events WHERE id = :id")
    suspend fun delete(id: Long)
}
