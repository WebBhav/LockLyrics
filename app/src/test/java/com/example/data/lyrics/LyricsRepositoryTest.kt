package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibTrackDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsRepositoryTest {

    private class FakeLyricsDao : LyricsDao {
        private val store = MutableStateFlow<Map<String, LyricsCacheEntity>>(emptyMap())

        override suspend fun getByKey(cacheKey: String): LyricsCacheEntity? = store.value[cacheKey]

        override fun observeCount(): Flow<Int> = store.map { it.size }

        override suspend fun upsert(entity: LyricsCacheEntity) {
            store.value = store.value + (entity.cacheKey to entity)
        }

        override suspend fun deleteByKey(cacheKey: String) {
            store.value = store.value - cacheKey
        }

        override suspend fun clearAll() {
            store.value = emptyMap()
        }
    }

    private class FakeLrcLibApi(
        var getHandler: (String, String, String?, Int?) -> Response<LrcLibTrackDto> = { _, _, _, _ ->
            notFoundResponse()
        },
        var searchHandler: (String) -> Response<List<LrcLibTrackDto>> = {
            Response.success(emptyList())
        },
    ) : LrcLibApi {
        var getCalls = 0
        var searchCalls = 0

        override suspend fun getLyrics(
            trackName: String,
            artistName: String,
            albumName: String?,
            duration: Int?,
        ): Response<LrcLibTrackDto> {
            getCalls++
            return getHandler(trackName, artistName, albumName, duration)
        }

        override suspend fun searchLyrics(query: String): Response<List<LrcLibTrackDto>> {
            searchCalls++
            return searchHandler(query)
        }
    }

    @Test
    fun `fetches synced lyrics from api get and serves subsequent lookup from cache`() = runTest {
        val dao = FakeLyricsDao()
        val api = FakeLrcLibApi(
            getHandler = { track, artist, _, duration ->
                assertEquals("Blinding Lights", track)
                assertEquals("The Weeknd", artist)
                assertEquals(200, duration)
                Response.success(
                    LrcLibTrackDto(
                        id = 1L,
                        trackName = track,
                        artistName = artist,
                        duration = 200.0,
                        syncedLyrics = "[00:10.00] I've been tryna call\n[00:14.50] I've been on my own",
                        plainLyrics = "I've been tryna call",
                    )
                )
            }
        )
        val repo = LyricsRepository(api, dao, UnconfinedTestDispatcher(testScheduler))

        val first = repo.getLyrics(
            title = "Blinding Lights (Official Video)",
            artist = "The Weeknd - Topic",
            durationMs = 200_000L,
        )
        assertTrue(first is LyricsResult.Synced)
        first as LyricsResult.Synced
        assertFalse(first.fromCache)
        assertEquals(2, first.lines.size)
        assertEquals(1, api.getCalls)

        val second = repo.getLyrics(
            title = "Blinding Lights",
            artist = "The Weeknd",
            durationMs = 200_000L,
        )
        assertTrue(second is LyricsResult.Synced)
        assertTrue((second as LyricsResult.Synced).fromCache)
        assertEquals(1, api.getCalls)
    }

    @Test
    fun `falls back to search on 404 and picks closest duration within 3 seconds`() = runTest {
        val dao = FakeLyricsDao()
        val api = FakeLrcLibApi(
            getHandler = { _, _, _, _ -> notFoundResponse() },
            searchHandler = {
                Response.success(
                    listOf(
                        LrcLibTrackDto(
                            id = 1L,
                            duration = 240.0, // 10s off -> ignored
                            syncedLyrics = "[00:01.00] Wrong track",
                        ),
                        LrcLibTrackDto(
                            id = 2L,
                            duration = 232.5, // 2.5s off
                            syncedLyrics = "[00:02.00] Further match",
                        ),
                        LrcLibTrackDto(
                            id = 3L,
                            duration = 229.0, // 1.0s off -> closest within 3s
                            syncedLyrics = "[00:05.00] Closest match",
                        ),
                    )
                )
            }
        )
        val repo = LyricsRepository(api, dao, UnconfinedTestDispatcher(testScheduler))

        val result = repo.getLyrics(title = "Dreams", artist = "Fleetwood Mac", durationMs = 230_000L)

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertEquals("Closest match", result.lines.single().text)
        assertEquals(1, api.getCalls)
        assertEquals(1, api.searchCalls)
    }

    @Test
    fun `caches not found marker when search has no match within 3 seconds and avoids requery`() = runTest {
        val dao = FakeLyricsDao()
        val api = FakeLrcLibApi(
            getHandler = { _, _, _, _ -> notFoundResponse() },
            searchHandler = {
                Response.success(
                    listOf(
                        LrcLibTrackDto(
                            id = 10L,
                            duration = 215.0, // 15s off from 200s -> rejected
                            syncedLyrics = "[00:01.00] Too far",
                        )
                    )
                )
            }
        )
        val repo = LyricsRepository(api, dao, UnconfinedTestDispatcher(testScheduler))

        val first = repo.getLyrics(title = "Rare Track", artist = "Unknown", durationMs = 200_000L)
        assertTrue(first is LyricsResult.NotFound)
        assertFalse((first as LyricsResult.NotFound).fromCache)
        assertEquals(1, api.getCalls)
        assertEquals(1, api.searchCalls)

        val second = repo.getLyrics(title = "Rare Track", artist = "Unknown", durationMs = 200_000L)
        assertTrue(second is LyricsResult.NotFound)
        assertTrue((second as LyricsResult.NotFound).fromCache)
        assertEquals(1, api.getCalls)
        assertEquals(1, api.searchCalls)
    }

    @Test
    fun `falls back to plain lyrics when synced lyrics are absent`() = runTest {
        val dao = FakeLyricsDao()
        val api = FakeLrcLibApi(
            getHandler = { _, _, _, _ ->
                Response.success(
                    LrcLibTrackDto(
                        id = 20L,
                        duration = 180.0,
                        syncedLyrics = null,
                        plainLyrics = "Line one\n\nLine two",
                    )
                )
            }
        )
        val repo = LyricsRepository(api, dao, UnconfinedTestDispatcher(testScheduler))

        val result = repo.getLyrics(title = "Acoustic Song", artist = "Indie Artist", durationMs = 180_000L)

        assertTrue(result is LyricsResult.Plain)
        assertEquals(listOf("Line one", "Line two"), (result as LyricsResult.Plain).lines)
    }

    companion object {
        private fun notFoundResponse(): Response<LrcLibTrackDto> = Response.error(
            404,
            """{"statusCode":404,"message":"Not found"}""".toResponseBody("application/json".toMediaType()),
        )
    }
}
