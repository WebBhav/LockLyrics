package com.example.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.lyrics.SongOffsetRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SongOffsetDaoTest {

    private lateinit var database: LyricsDatabase
    private lateinit var dao: SongOffsetDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, LyricsDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.songOffsetDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upsert, query, observe, update, and delete per-song offsets cleanly`() = runBlocking {
        val keyA = "blinding lights|the weeknd|200"
        val keyB = "take on me|a ha|225"

        assertNull(dao.getByKey(keyA))

        dao.upsert(SongOffsetEntity(songKey = keyA, offsetMs = 350, updatedAt = 1_000L))
        dao.upsert(SongOffsetEntity(songKey = keyB, offsetMs = -750, updatedAt = 1_500L))

        assertEquals(350, dao.getByKey(keyA)?.offsetMs)
        assertEquals(-750, dao.getByKey(keyB)?.offsetMs)
        assertEquals(350, dao.observeByKey(keyA).first()?.offsetMs)

        // Update existing key without affecting other songs
        dao.upsert(SongOffsetEntity(songKey = keyA, offsetMs = -1_200, updatedAt = 2_000L))
        assertEquals(-1_200, dao.getByKey(keyA)?.offsetMs)
        assertEquals(-750, dao.getByKey(keyB)?.offsetMs)

        // Delete one key
        dao.deleteByKey(keyA)
        assertNull(dao.getByKey(keyA))
        assertEquals(-750, dao.getByKey(keyB)?.offsetMs)
    }

    @Test
    fun `repository migrates legacy global offset as fallback and supports clamping and explicit reset`() = runBlocking {
        val repo = SongOffsetRepository(
            dao = dao,
            ioDispatcher = Dispatchers.Unconfined,
            clockMs = { 5_000L },
        )
        val songKey = "dreams|fleetwood mac|257"

        // Unsaved song inherits legacy global offset fallback (+450ms)
        val inherited = repo.observeOffsetMs(songKey, defaultFallbackFlow = flowOf(450)).first()
        assertEquals(450, inherited)

        // Saving clamps to [-5000, +5000]
        repo.setOffsetMs(songKey, 9_999)
        assertEquals(5_000, repo.observeOffsetMs(songKey, defaultFallbackFlow = flowOf(450)).first())

        repo.setOffsetMs(songKey, -8_888)
        assertEquals(-5_000, repo.observeOffsetMs(songKey, defaultFallbackFlow = flowOf(450)).first())

        // Reset persists explicit 0 so legacy global fallback does not bleed back in
        repo.resetOffsetMs(songKey)
        assertEquals(0, repo.observeOffsetMs(songKey, defaultFallbackFlow = flowOf(450)).first())
        assertEquals(0, dao.getByKey(songKey)?.offsetMs)
    }
}
