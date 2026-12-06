package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SongOffsetDao {

    @Query("SELECT * FROM song_offsets WHERE songKey = :songKey LIMIT 1")
    fun observeByKey(songKey: String): Flow<SongOffsetEntity?>

    @Query("SELECT * FROM song_offsets WHERE songKey = :songKey LIMIT 1")
    suspend fun getByKey(songKey: String): SongOffsetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SongOffsetEntity)

    @Query("DELETE FROM song_offsets WHERE songKey = :songKey")
    suspend fun deleteByKey(songKey: String)

    @Query("DELETE FROM song_offsets")
    suspend fun clearAll()
}
