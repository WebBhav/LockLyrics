package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "lyrics_cache")
data class LyricsCacheEntity(
    @PrimaryKey val cacheKey: String,
    val title: String,
    val artist: String,
    val durationSec: Int,
    val syncedLyrics: String?,
    val plainLyrics: String?,
    val instrumental: Boolean,
    val isNotFound: Boolean,
    val fetchedAtMs: Long = System.currentTimeMillis(),
    val providerName: String = "",
    val timingQuality: String = "LINE",
    val format: String = "LRC",
)
