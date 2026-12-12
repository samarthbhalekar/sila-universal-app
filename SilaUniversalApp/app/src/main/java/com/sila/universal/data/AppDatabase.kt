package com.sila.universal.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        FormSchemaEntity::class,
        LocalRecordEntity::class,
        PendingOpEntity::class,
        PhotoEntity::class,
        SyncLogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projects(): ProjectDao
    abstract fun schemas(): SchemaDao
    abstract fun records(): RecordDao
    abstract fun ops(): PendingOpDao
    abstract fun photos(): PhotoDao
    abstract fun logs(): SyncLogDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "sila_universal.db")
                // Never destroy pending data silently: add real migrations when the schema changes.
                .build()
    }
}
