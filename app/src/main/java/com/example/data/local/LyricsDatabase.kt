package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [LyricsCacheEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class LyricsDatabase : RoomDatabase() {
    abstract fun lyricsDao(): LyricsDao

    companion object {
        private const val DATABASE_NAME = "lock_lyrics_cache.db"

        fun create(context: Context): LyricsDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                LyricsDatabase::class.java,
                DATABASE_NAME,
            ).fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
