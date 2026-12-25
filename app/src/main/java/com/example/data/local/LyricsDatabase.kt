package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [LyricsCacheEntity::class, SongOffsetEntity::class],
    version = 4,
    exportSchema = false,
)
abstract class LyricsDatabase : RoomDatabase() {
    abstract fun lyricsDao(): LyricsDao
    abstract fun songOffsetDao(): SongOffsetDao

    companion object {
        private const val DATABASE_NAME = "lock_lyrics_cache.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_offsets` (
                        `songKey` TEXT NOT NULL,
                        `offsetMs` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`songKey`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `lyrics_cache` ADD COLUMN `providerName` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `lyrics_cache` ADD COLUMN `timingQuality` TEXT NOT NULL DEFAULT 'LINE'"
                )
                db.execSQL(
                    "ALTER TABLE `lyrics_cache` ADD COLUMN `format` TEXT NOT NULL DEFAULT 'LRC'"
                )
            }
        }

        fun create(context: Context): LyricsDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                LyricsDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
        }
    }
}
