package com.juice.battery.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ReadingEntity::class,
        DeviceEntity::class,
        ConnectionEventEntity::class,
        ChargeEventEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class JuiceDatabase : RoomDatabase() {
    abstract fun readingDao(): ReadingDao
    abstract fun deviceDao(): DeviceDao
    abstract fun connectionEventDao(): ConnectionEventDao
    abstract fun chargeEventDao(): ChargeEventDao

    companion object {
        fun build(context: Context): JuiceDatabase =
            Room.databaseBuilder(context.applicationContext, JuiceDatabase::class.java, "juice.db")
                .build()
    }
}
