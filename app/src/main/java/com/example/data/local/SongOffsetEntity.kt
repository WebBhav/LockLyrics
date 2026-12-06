package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "song_offsets")
data class SongOffsetEntity(
    @PrimaryKey val songKey: String,
    val offsetMs: Int,
    val updatedAt: Long = System.currentTimeMillis(),
)
