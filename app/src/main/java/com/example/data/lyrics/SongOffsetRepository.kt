package com.example.data.lyrics

import com.example.data.local.SongOffsetDao
import com.example.data.local.SongOffsetEntity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

class SongOffsetRepository(
    private val dao: SongOffsetDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {

    /**
     * Observes the persisted per-song offset for [songKey]. If no per-song entry exists yet,
     * falls back to [defaultFallbackFlow] (used to migrate any previously saved global offset).
     */
    fun observeOffsetMs(
        songKey: String,
        defaultFallbackFlow: Flow<Int>,
    ): Flow<Int> {
        if (songKey.isBlank()) return flowOf(0)
        return combine(
            dao.observeByKey(songKey),
            defaultFallbackFlow,
        ) { entity, fallback ->
            val raw = entity?.offsetMs ?: fallback
            raw.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        }
    }

    suspend fun setOffsetMs(songKey: String, offsetMs: Int) = withContext(ioDispatcher) {
        if (songKey.isBlank()) return@withContext
        val clamped = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        dao.upsert(
            SongOffsetEntity(
                songKey = songKey,
                offsetMs = clamped,
                updatedAt = clockMs(),
            )
        )
    }

    suspend fun resetOffsetMs(songKey: String) = withContext(ioDispatcher) {
        if (songKey.isBlank()) return@withContext
        // Persist explicit 0 so a song with a legacy global default resets cleanly to 0 ms.
        dao.upsert(
            SongOffsetEntity(
                songKey = songKey,
                offsetMs = 0,
                updatedAt = clockMs(),
            )
        )
    }

    companion object {
        const val MIN_OFFSET_MS = -5_000
        const val MAX_OFFSET_MS = 5_000
        const val STEP_MS = 50
    }
}
