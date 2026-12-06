@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsRepositoryFallbackTest {

    private class FakeLyricsDao : LyricsDao {
        private val store = LinkedHashMap<String, LyricsCacheEntity>()
        private val countFlow = MutableStateFlow(0)

        override suspend fun getByKey(cacheKey: String): LyricsCacheEntity? = store[cacheKey]

        override fun observeCount(): Flow<Int> = countFlow

        override suspend fun upsert(entity: LyricsCacheEntity) {
            store[entity.cacheKey] = entity
            countFlow.value = store.size
        }

        override suspend fun deleteByKey(cacheKey: String) {
            store.remove(cacheKey)
            countFlow.value = store.size
        }

        override suspend fun clearAll() {
            store.clear()
            countFlow.value = 0
        }
    }

    private class FakeLyricsProvider(
        override val name: String,
        private val block: suspend (TrackQuery) -> ProviderResult,
    ) : LyricsProvider {
        var callCount: Int = 0
            private set

        override suspend fun fetch(q: TrackQuery): ProviderResult {
            callCount++
            return block(q)
        }
    }

    @Test
    fun `lrclib NotFound falls through to lrcmux Synced and caches providerName`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) { ProviderResult.NotFound }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:10.00]Hello from fallback")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics("Midnight", "Artist", "Album", 200_000L)

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertFalse(result.fromCache)
        assertEquals(LrcMuxProvider.PROVIDER_NAME, result.sourceName)
        assertEquals("Hello from fallback", result.lines.single().text)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)

        // Second lookup is served from cache with providerName preserved and zero provider calls
        val cached = repo.getLyrics("Midnight", "Artist", "Album", 200_000L)
        assertTrue(cached is LyricsResult.Synced)
        cached as LyricsResult.Synced
        assertTrue(cached.fromCache)
        assertEquals(LrcMuxProvider.PROVIDER_NAME, cached.sourceName)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)
    }

    @Test
    fun `lrclib exception falls through to fallback provider`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            throw RuntimeException("Simulated network blowup")
        }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:05.00]Recovered by fallback")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics("Storm", "Band", "", 180_000L)

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertEquals(LrcMuxProvider.PROVIDER_NAME, result.sourceName)
        assertEquals("Recovered by fallback", result.lines.single().text)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)
    }

    @Test
    fun `lrclib timeout falls through to fallback provider`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            delay(20_000L)
            ProviderResult.Synced("[00:01.00]Too slow")
        }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:02.00]Fast fallback")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            providerTimeoutMs = 8_000L,
        )

        val result = repo.getLyrics("Slow Track", "Artist", "", 210_000L)

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertEquals(LrcMuxProvider.PROVIDER_NAME, result.sourceName)
        assertEquals("Fast fallback", result.lines.single().text)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)
    }

    @Test
    fun `both NotFound caches for 24 hours then refetches after expiry`() = runTest {
        val dao = FakeLyricsDao()
        var nowMs = 1_000_000L
        var fallbackReady = false
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) { ProviderResult.NotFound }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            if (fallbackReady) {
                ProviderResult.Synced("[00:12.00]Now available")
            } else {
                ProviderResult.NotFound
            }
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            clockMs = { nowMs },
        )

        // First call: both return NotFound -> stored as 24h negative cache
        val first = repo.getLyrics("Rare Song", "Indie", "", 190_000L)
        assertTrue(first is LyricsResult.NotFound)
        assertFalse((first as LyricsResult.NotFound).fromCache)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)

        // Within 24h (23h 59m later): zero provider calls
        nowMs += LyricsRepository.NEGATIVE_CACHE_TTL_MS - 60_000L
        val withinTtl = repo.getLyrics("Rare Song", "Indie", "", 190_000L)
        assertTrue(withinTtl is LyricsResult.NotFound)
        assertTrue((withinTtl as LyricsResult.NotFound).fromCache)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)

        // After 24h: negative cache expires and refetches from providers
        fallbackReady = true
        nowMs += 60_001L
        val afterTtl = repo.getLyrics("Rare Song", "Indie", "", 190_000L)
        assertTrue(afterTtl is LyricsResult.Synced)
        afterTtl as LyricsResult.Synced
        assertFalse(afterTtl.fromCache)
        assertEquals(LrcMuxProvider.PROVIDER_NAME, afterTtl.sourceName)
        assertEquals(2, lrclib.callCount)
        assertEquals(2, lrcmux.callCount)
    }

    @Test
    fun `lrclib PlainOnly with fallback Synced prefers Synced from fallback`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            ProviderResult.PlainOnly("Plain line one\nPlain line two")
        }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:08.00]Synced line one\n[00:12.00]Synced line two")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics("Hybrid", "Singer", "", 220_000L)

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertEquals(LrcMuxProvider.PROVIDER_NAME, result.sourceName)
        assertEquals(2, result.lines.size)
        assertEquals(1, lrclib.callCount)
        assertEquals(1, lrcmux.callCount)
    }

    @Test
    fun `lrclib PlainOnly with fallback NotFound uses lrclib Plain`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            ProviderResult.PlainOnly("Unsynced line one\nUnsynced line two")
        }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.NotFound
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics("Acoustic", "Singer", "", 180_000L)

        assertTrue(result is LyricsResult.Plain)
        result as LyricsResult.Plain
        assertEquals(LrclibProvider.PROVIDER_NAME, result.sourceName)
        assertEquals(listOf("Unsynced line one", "Unsynced line two"), result.lines)
    }

    @Test
    fun `cache hit makes zero provider calls`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:01.00]Cached line")
        }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:01.00]Should not be called")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        // Populate cache
        val first = repo.getLyrics("Hit", "Artist", "", 180_000L)
        assertTrue(first is LyricsResult.Synced)
        assertEquals(1, lrclib.callCount)
        assertEquals(0, lrcmux.callCount)

        // Repeated calls hit cache only
        repeat(3) {
            val cached = repo.getLyrics("Hit", "Artist", "", 180_000L)
            assertTrue(cached is LyricsResult.Synced)
            assertTrue((cached as LyricsResult.Synced).fromCache)
        }
        assertEquals(1, lrclib.callCount)
        assertEquals(0, lrcmux.callCount)
    }

    @Test
    fun `fallback switch Off never calls lrcmux`() = runTest {
        val dao = FakeLyricsDao()
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) { ProviderResult.NotFound }
        val lrcmux = FakeLyricsProvider(LrcMuxProvider.PROVIDER_NAME) {
            ProviderResult.Synced("[00:01.00]Should never be invoked")
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = lrcmux,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics(
            title = "Primary Only",
            artist = "Artist",
            durationMs = 195_000L,
            fallbackEnabled = false,
        )

        assertTrue(result is LyricsResult.NotFound)
        assertEquals(1, lrclib.callCount)
        assertEquals(0, lrcmux.callCount)
    }

    @Test
    fun `forceRefresh clears only current song cache entry and refetches`() = runTest {
        val dao = FakeLyricsDao()
        var attempt = 0
        val lrclib = FakeLyricsProvider(LrclibProvider.PROVIDER_NAME) {
            attempt++
            if (attempt == 1) {
                ProviderResult.NotFound
            } else {
                ProviderResult.Synced("[00:03.00]Found on retry")
            }
        }
        val repo = LyricsRepository(
            primaryProvider = lrclib,
            fallbackProvider = null,
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val first = repo.getLyrics("Retry Song", "Artist", "", 200_000L)
        assertTrue(first is LyricsResult.NotFound)

        // Retry with forceRefresh=true bypasses negative cache and updates cache with Synced
        val retried = repo.getLyrics("Retry Song", "Artist", "", 200_000L, forceRefresh = true)
        assertTrue(retried is LyricsResult.Synced)
        assertEquals("Found on retry", (retried as LyricsResult.Synced).lines.single().text)
        assertEquals(2, lrclib.callCount)
    }
}
