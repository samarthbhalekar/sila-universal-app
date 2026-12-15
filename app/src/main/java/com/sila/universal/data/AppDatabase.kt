package com.sila.universal.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        FormSchemaEntity::class,
        LocalRecordEntity::class,
        PendingOpEntity::class,
        PhotoEntity::class,
        SyncLogEntity::class,
        DownloadEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projects(): ProjectDao
    abstract fun schemas(): SchemaDao
    abstract fun records(): RecordDao
    abstract fun ops(): PendingOpDao
    abstract fun photos(): PhotoDao
    abstract fun logs(): SyncLogDao
    abstract fun downloads(): DownloadDao

    companion object {
        /** v1 -> v2: project description, icon, colour and "recently opened" tracking. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE projects ADD COLUMN description TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE projects ADD COLUMN icon TEXT NOT NULL DEFAULT 'dashboard'")
                db.execSQL("ALTER TABLE projects ADD COLUMN color INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN lastOpenedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE projects ADD COLUMN openCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2 -> v3: project-wise download history. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `downloads` (`id` TEXT NOT NULL, `projectId` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                        "`localPath` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `sourceUrl` TEXT, `publicUri` TEXT, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_downloads_projectId` ON `downloads` (`projectId`)")
            }
        }

        fun build(context: Context, name: String? = DB_NAME): AppDatabase {
            val b = if (name == null) Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            else Room.databaseBuilder(context, AppDatabase::class.java, name)
            // Never destroy local/pending data: only explicit migrations, no destructive fallback.
            return b.addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()
        }

        const val DB_NAME = "sila_universal.db"
    }
}
