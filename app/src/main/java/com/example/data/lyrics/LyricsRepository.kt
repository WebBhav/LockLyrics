package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.network.LrcLibApi
import com.example.domain.lyrics.LrcParser
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.TitleCleaner
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

sealed interface LyricsResult {
    data object Idle : LyricsResult
    data object Loading : LyricsResult

    data class Synced(
        val lines: List<LyricLine>,
        val rawLrc: String,
        val fromCache: Boolean,
        val sourceName: String = "",
    ) : LyricsResult

    data class Plain(
        val lines: List<String>,
        val rawPlain: String,
        val fromCache: Boolean,
        val sourceName: String = "",
    ) : LyricsResult

    data class NotFound(
        val instrumental: Boolean = false,
        val fromCache: Boolean = false,
        val sourceName: String = "",
    ) : LyricsResult

    data class Error(
        val message: String,
    ) : LyricsResult
}

data class ProviderTestOutcome(
    val providerName: String,
    val result: ProviderResult,
    val elapsedMs: Long,
)

class LyricsRepository(
    private val primaryProvider: LyricsProvider,
    private val fallbackProvider: LyricsProvider? = null,
    private val dao: LyricsDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val providerTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS,
) {

    /**
     * Convenience constructor kept for callers/tests supplying a single [LrcLibApi].
     */
    constructor(
        api: LrcLibApi,
        dao: LyricsDao,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clockMs: () -> Long = System::currentTimeMillis,
    ) : this(
        primaryProvider = LrclibProvider(api),
        fallbackProvider = null,
        dao = dao,
        ioDispatcher = ioDispatcher,
        clockMs = clockMs,
    )

    val cachedCount: Flow<Int> = dao.observeCount()

    val configuredProviderNames: List<String>
        get() = listOfNotNull(primaryProvider.name, fallbackProvider?.name)

    suspend fun getLyrics(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        fallbackEnabled: Boolean = true,
        forceRefresh: Boolean = false,
    ): LyricsResult = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext LyricsResult.Idle

        val cleaned = TitleCleaner.clean(title = title, artist = artist, album = album)
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToInt() else 0
        val cacheKey = TitleCleaner.buildCacheKey(
            title = cleaned.title,
            artist = cleaned.artist,
            durationSec = durationSec,
        )

        if (forceRefresh) {
            dao.deleteByKey(cacheKey)
        } else {
            val cached = dao.getByKey(cacheKey)
            if (cached != null) {
                val isExpiredNegative = cached.isNotFound &&
                    !cached.instrumental &&
                    (clockMs() - cached.fetchedAtMs) >= NEGATIVE_CACHE_TTL_MS
                if (!isExpiredNegative) {
                    return@withContext cached.toLyricsResult(fromCache = true)
                }
            }
        }

        val query = TrackQuery(
            cleanTitle = cleaned.title,
            cleanArtist = cleaned.artist,
            album = cleaned.album,
            durationSec = durationSec,
        )

        val activeProviders = if (fallbackEnabled && fallbackProvider != null) {
            listOf(primaryProvider, fallbackProvider)
        } else {
            listOf(primaryProvider)
        }

        var bestPlainText: String? = null
        var bestPlainProvider: String = ""
        var instrumentalProvider: String? = null
        var sawNotFound = false
        var lastErrorReason: String? = null

        for (provider in activeProviders) {
            val outcome = fetchFromProviderSafely(provider, query)
            when (outcome) {
                is ProviderResult.Synced -> {
                    val parsed = LrcParser.parse(outcome.lrcText)
                    if (parsed.isNotEmpty()) {
                        val entity = LyricsCacheEntity(
                            cacheKey = cacheKey,
                            title = cleaned.title,
                            artist = cleaned.artist,
                            durationSec = durationSec,
                            syncedLyrics = outcome.lrcText,
                            plainLyrics = bestPlainText,
                            instrumental = false,
                            isNotFound = false,
                            fetchedAtMs = clockMs(),
                            providerName = provider.name,
                        )
                        dao.upsert(entity)
                        return@withContext LyricsResult.Synced(
                            lines = parsed,
                            rawLrc = outcome.lrcText,
                            fromCache = false,
                            sourceName = provider.name,
                        )
                    } else {
                        sawNotFound = true
                    }
                }

                is ProviderResult.PlainOnly -> {
                    if (bestPlainText == null && outcome.text.isNotBlank()) {
                        bestPlainText = outcome.text
                        bestPlainProvider = provider.name
                    }
                }

                ProviderResult.Instrumental -> {
                    if (instrumentalProvider == null) {
                        instrumentalProvider = provider.name
                    }
                }

                ProviderResult.NotFound -> {
                    sawNotFound = true
                }

                is ProviderResult.Error -> {
                    lastErrorReason = outcome.reason
                }
            }
        }

        // No provider returned synced lyrics — fall back to plain lyrics if any provider had them
        if (!bestPlainText.isNullOrBlank()) {
            val plainLines = bestPlainText
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (plainLines.isNotEmpty()) {
                val entity = LyricsCacheEntity(
                    cacheKey = cacheKey,
                    title = cleaned.title,
                    artist = cleaned.artist,
                    durationSec = durationSec,
                    syncedLyrics = null,
                    plainLyrics = bestPlainText,
                    instrumental = false,
                    isNotFound = false,
                    fetchedAtMs = clockMs(),
                    providerName = bestPlainProvider,
                )
                dao.upsert(entity)
                return@withContext LyricsResult.Plain(
                    lines = plainLines,
                    rawPlain = bestPlainText,
                    fromCache = false,
                    sourceName = bestPlainProvider,
                )
            }
        }

        // Instrumental result from any provider
        if (instrumentalProvider != null) {
            val entity = LyricsCacheEntity(
                cacheKey = cacheKey,
                title = cleaned.title,
                artist = cleaned.artist,
                durationSec = durationSec,
                syncedLyrics = null,
                plainLyrics = null,
                instrumental = true,
                isNotFound = true,
                fetchedAtMs = clockMs(),
                providerName = instrumentalProvider,
            )
            dao.upsert(entity)
            return@withContext LyricsResult.NotFound(
                instrumental = true,
                fromCache = false,
                sourceName = instrumentalProvider,
            )
        }

        // Cache 24h NotFound marker only when we didn't fail purely due to errors
        if (sawNotFound) {
            val entity = LyricsCacheEntity(
                cacheKey = cacheKey,
                title = cleaned.title,
                artist = cleaned.artist,
                durationSec = durationSec,
                syncedLyrics = null,
                plainLyrics = null,
                instrumental = false,
                isNotFound = true,
                fetchedAtMs = clockMs(),
                providerName = "",
            )
            dao.upsert(entity)
            return@withContext LyricsResult.NotFound(
                instrumental = false,
                fromCache = false,
                sourceName = "",
            )
        }

        LyricsResult.Error(lastErrorReason ?: "Could not reach lyrics providers")
    }

    /**
     * Removes only the cached entry for a specific track so the next fetch hits the providers.
     */
    suspend fun clearTrackCache(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
    ) = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext
        val cleaned = TitleCleaner.clean(title = title, artist = artist, album = album)
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToInt() else 0
        val cacheKey = TitleCleaner.buildCacheKey(
            title = cleaned.title,
            artist = cleaned.artist,
            durationSec = durationSec,
        )
        dao.deleteByKey(cacheKey)
    }

    /**
     * Tests every configured provider independently for the given track (bypassing cache)
     * and returns each provider's result and elapsed time in milliseconds.
     */
    suspend fun testProviders(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
    ): List<ProviderTestOutcome> = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext emptyList()
        val cleaned = TitleCleaner.clean(title = title, artist = artist, album = album)
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToInt() else 0
        val query = TrackQuery(
            cleanTitle = cleaned.title,
            cleanArtist = cleaned.artist,
            album = cleaned.album,
            durationSec = durationSec,
        )
        val providers = listOfNotNull(primaryProvider, fallbackProvider)
        providers.map { provider ->
            val startMs = clockMs()
            val result = fetchFromProviderSafely(provider, query)
            val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
            ProviderTestOutcome(
                providerName = provider.name,
                result = result,
                elapsedMs = elapsedMs,
            )
        }
    }

    suspend fun clearCache() = withContext(ioDispatcher) {
        dao.clearAll()
    }

    private suspend fun fetchFromProviderSafely(
        provider: LyricsProvider,
        query: TrackQuery,
    ): ProviderResult {
        return try {
            withTimeout(providerTimeoutMs) {
                provider.fetch(query)
            }
        } catch (_: TimeoutCancellationException) {
            ProviderResult.Error("Timed out after ${providerTimeoutMs / 1000L}s")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ProviderResult.Error(t.message ?: "Provider request failed")
        }
    }

    private fun LyricsCacheEntity.toLyricsResult(fromCache: Boolean): LyricsResult {
        if (!syncedLyrics.isNullOrBlank()) {
            val parsed = LrcParser.parse(syncedLyrics)
            if (parsed.isNotEmpty()) {
                return LyricsResult.Synced(
                    lines = parsed,
                    rawLrc = syncedLyrics,
                    fromCache = fromCache,
                    sourceName = providerName,
                )
            }
        }

        if (!plainLyrics.isNullOrBlank()) {
            val plainLines = plainLyrics
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (plainLines.isNotEmpty()) {
                return LyricsResult.Plain(
                    lines = plainLines,
                    rawPlain = plainLyrics,
                    fromCache = fromCache,
                    sourceName = providerName,
                )
            }
        }

        return LyricsResult.NotFound(
            instrumental = instrumental,
            fromCache = fromCache,
            sourceName = providerName,
        )
    }

    companion object {
        const val MAX_DURATION_TOLERANCE_SEC = LrclibProvider.MAX_DURATION_TOLERANCE_SEC
        const val DEFAULT_PROVIDER_TIMEOUT_MS = 8_000L
        const val NEGATIVE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
