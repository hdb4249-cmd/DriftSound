package com.brgvlabs.driftsound.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.brgvlabs.driftsound.data.dao.SoundDao
import com.brgvlabs.driftsound.data.model.CustomMix
import com.brgvlabs.driftsound.data.model.SoundEntity
import com.brgvlabs.driftsound.data.model.SynthPreset
import com.brgvlabs.driftsound.data.model.UsageSession

@Database(
    entities = [SoundEntity::class, CustomMix::class, SynthPreset::class, UsageSession::class],
    version = 4,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun soundDao(): SoundDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `synth_presets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `noiseColor` TEXT NOT NULL,
                        `highPassHz` REAL NOT NULL,
                        `lowPassHz` REAL NOT NULL,
                        `volume` REAL NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `usage_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `soundId` TEXT NOT NULL,
                        `soundName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `startedAtMillis` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `completedWithTimer` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `synth_presets` ADD COLUMN `waveLfoEnabled` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "driftsound_db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
