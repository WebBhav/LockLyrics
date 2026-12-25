package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.network.LrcLibApi
import com.example.domain.lyrics.EnhancedLrcParser
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TitleCleaner
import com.example.domain.lyrics.TrackMatcher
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
        val timingQuality: TimingQuality = TimingQuality.LINE,
        val format: LyricsFormat = LyricsFormat.LRC,
    ) : LyricsResult {
        val isWordTimingReal: Boolean
            get() = timingQuality == TimingQuality.WORD && lines.any { it.words.isNotEmpty() }
    }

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
    val providerId: String = providerName.lowercase(),
    val timingQuality: TimingQuality = result.toTimingQuality(),
    val isWordTimingReal: Boolean = timingQuality == TimingQuality.WORD,
)

private fun ProviderResult.toTimingQuality(): TimingQuality = when (this) {
    is ProviderResult.Synced -> timingQuality
    is ProviderResult.PlainOnly -> TimingQuality.PLAIN
    else -> TimingQuality.NONE
}

class LyricsRepository(
    private val providers: List<LyricsProvider>,
    private val dao: LyricsDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val providerTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS,
) {

    /**
     * Two-provider constructor kept for backwards compatibility with existing callers/tests.
     */
    constructor(
        primaryProvider: LyricsProvider,
        fallbackProvider: LyricsProvider? = null,
        dao: LyricsDao,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clockMs: () -> Long = System::currentTimeMillis,
        providerTimeoutMs: Long = DEFAULT_PROVIDER_TIMEOUT_MS,
    ) : this(
        providers = listOfNotNull(primaryProvider, fallbackProvider),
        dao = dao,
        ioDispatcher = ioDispatcher,
        clockMs = clockMs,
        providerTimeoutMs = providerTimeoutMs,
    )

    /**
     * Convenience constructor kept for callers/tests supplying a single [LrcLibApi].
     */
    constructor(
        api: LrcLibApi,
        dao: LyricsDao,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        clockMs: () -> Long = System::currentTimeMillis,
    ) : this(
        providers = listOf(LrclibProvider(api)),
        dao = dao,
        ioDispatcher = ioDispatcher,
        clockMs = clockMs,
    )

    val cachedCount: Flow<Int> = dao.observeCount()

    val configuredProviderNames: List<String>
        get() = providers.map { it.name }

    val configuredProviders: List<LyricsProvider>
        get() = providers

    suspend fun getLyrics(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        fallbackEnabled: Boolean = true,
        forceRefresh: Boolean = false,
        isrc: String = "",
        enabledProviderIds: Set<String>? = null,
        providerOrder: List<String>? = null,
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
            isrc = isrc.trim(),
        )

        val activeProviders = resolveActiveProviders(
            fallbackEnabled = fallbackEnabled,
            enabledProviderIds = enabledProviderIds,
            providerOrder = providerOrder,
        )
        if (activeProviders.isEmpty()) {
            return@withContext LyricsResult.Error("No lyric providers are enabled")
        }

        var bestSynced: CandidateSynced? = null
        var bestPlainText: String? = null
        var bestPlainProvider = ""
        var instrumentalProvider: String? = null
        var sawNotFound = false
        var lastErrorReason: String? = null

        for (index in activeProviders.indices) {
            val provider = activeProviders[index]
            // Once we have a LINE match, skip remaining providers that cannot deliver WORD timing
            if (bestSynced != null &&
                bestSynced.timingQuality == TimingQuality.LINE &&
                !provider.supportsWordTiming
            ) {
                continue
            }

            val outcome = fetchFromProviderSafely(provider, query)
            when (outcome) {
                is ProviderResult.Synced -> {
                    val parsedLines = if (outcome.parsedLines.isNotEmpty()) {
                        TrackMatcher.validateAndNormalizeLines(outcome.parsedLines)
                    } else {
                        val parsed = EnhancedLrcParser.parse(outcome.lrcText)
                        TrackMatcher.validateAndNormalizeLines(parsed.lines)
                    }
                    if (parsedLines.isNotEmpty()) {
                        val detectedQuality = TrackMatcher.detectTimingQuality(parsedLines)
                        val effectiveQuality = if (outcome.timingQuality == TimingQuality.WORD && detectedQuality == TimingQuality.WORD) {
                            TimingQuality.WORD
                        } else {
                            detectedQuality
                        }
                        val effectiveFormat = if (effectiveQuality == TimingQuality.WORD) {
                            if (outcome.format == LyricsFormat.TTML) LyricsFormat.TTML else LyricsFormat.ENHANCED_LRC
                        } else {
                            outcome.format.takeUnless { it == LyricsFormat.PLAIN } ?: LyricsFormat.LRC
                        }
                        val serializedLrc = if (effectiveQuality == TimingQuality.WORD &&
                            !EnhancedLrcParser.containsEnhancedWordTags(outcome.lrcText)
                        ) {
                            EnhancedLrcParser.encode(parsedLines)
                        } else {
                            outcome.lrcText
                        }
                        val resolvedName = outcome.resolvedSourceName?.takeIf { it.isNotBlank() } ?: provider.name
                        val candidate = CandidateSynced(
                            lines = parsedLines,
                            rawLrc = serializedLrc,
                            providerName = resolvedName,
                            timingQuality = effectiveQuality,
                            format = effectiveFormat,
                        )
                        if (bestSynced == null || candidate.timingQuality.rank > bestSynced.timingQuality.rank) {
                            bestSynced = candidate
                        }
                        // Return immediately on validated WORD timing; otherwise check remaining word-capable providers
                        if (bestSynced.timingQuality == TimingQuality.WORD) {
                            break
                        }
                        val hasRemainingWordCapable = activeProviders
                            .drop(index + 1)
                            .any { it.supportsWordTiming }
                        if (!hasRemainingWordCapable) {
                            break
                        }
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

        if (bestSynced != null) {
            val entity = LyricsCacheEntity(
                cacheKey = cacheKey,
                title = cleaned.title,
                artist = cleaned.artist,
                durationSec = durationSec,
                syncedLyrics = bestSynced.rawLrc,
                plainLyrics = bestPlainText,
                instrumental = false,
                isNotFound = false,
                fetchedAtMs = clockMs(),
                providerName = bestSynced.providerName,
                timingQuality = bestSynced.timingQuality.name,
                format = bestSynced.format.name,
            )
            dao.upsert(entity)
            return@withContext LyricsResult.Synced(
                lines = bestSynced.lines,
                rawLrc = bestSynced.rawLrc,
                fromCache = false,
                sourceName = bestSynced.providerName,
                timingQuality = bestSynced.timingQuality,
                format = bestSynced.format,
            )
        }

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
                    timingQuality = TimingQuality.PLAIN.name,
                    format = LyricsFormat.PLAIN.name,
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
                timingQuality = TimingQuality.NONE.name,
                format = LyricsFormat.PLAIN.name,
            )
            dao.upsert(entity)
            return@withContext LyricsResult.NotFound(
                instrumental = true,
                fromCache = false,
                sourceName = instrumentalProvider,
            )
        }

        // Never negative-cache a track when any provider hit 401/auth, 429/rate-limit, timeout, or network error
        if (sawNotFound && lastErrorReason == null) {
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
                timingQuality = TimingQuality.NONE.name,
                format = LyricsFormat.PLAIN.name,
            )
            dao.upsert(entity)
            return@withContext LyricsResult.NotFound(
                instrumental = false,
                fromCache = false,
                sourceName = "",
            )
        }

        if (sawNotFound && lastErrorReason != null) {
            return@withContext LyricsResult.NotFound(
                instrumental = false,
                fromCache = false,
                sourceName = "",
            )
        }

        LyricsResult.Error(lastErrorReason ?: "Could not reach lyrics providers")
    }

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

    suspend fun testProviders(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        isrc: String = "",
        providerOrder: List<String>? = null,
    ): List<ProviderTestOutcome> = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext emptyList()
        val cleaned = TitleCleaner.clean(title = title, artist = artist, album = album)
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToInt() else 0
        val query = TrackQuery(
            cleanTitle = cleaned.title,
            cleanArtist = cleaned.artist,
            album = cleaned.album,
            durationSec = durationSec,
            isrc = isrc.trim(),
        )
        val ordered = orderProviders(providers, providerOrder)
        ordered.map { provider ->
            val startMs = clockMs()
            val result = fetchFromProviderSafely(provider, query)
            val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
            ProviderTestOutcome(
                providerName = provider.name,
                providerId = provider.id,
                result = result,
                elapsedMs = elapsedMs,
                timingQuality = result.toTimingQuality(),
                isWordTimingReal = result is ProviderResult.Synced && result.timingQuality == TimingQuality.WORD,
            )
        }
    }

    suspend fun clearCache() = withContext(ioDispatcher) {
        dao.clearAll()
    }

    private fun resolveActiveProviders(
        fallbackEnabled: Boolean,
        enabledProviderIds: Set<String>?,
        providerOrder: List<String>?,
    ): List<LyricsProvider> {
        val ordered = orderProviders(providers, providerOrder)
        if (enabledProviderIds != null) {
            return ordered.filter { provider ->
                provider.id in enabledProviderIds ||
                    (provider.id != LyricsProviderIds.LRCLIB && fallbackEnabled && provider.id in enabledProviderIds)
            }
        }
        return if (fallbackEnabled) ordered else ordered.take(1)
    }

    private fun orderProviders(
        source: List<LyricsProvider>,
        providerOrder: List<String>?,
    ): List<LyricsProvider> {
        if (providerOrder.isNullOrEmpty()) return source
        val rankMap = providerOrder.withIndex().associate { (idx, id) -> id.lowercase() to idx }
        return source.withIndex()
            .sortedWith(
                compareBy<IndexedValue<LyricsProvider>> { rankMap[it.value.id.lowercase()] ?: Int.MAX_VALUE }
                    .thenBy { it.index }
            )
            .map { it.value }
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
            val parsed = EnhancedLrcParser.parse(syncedLyrics)
            val validated = TrackMatcher.validateAndNormalizeLines(parsed.lines)
            if (validated.isNotEmpty()) {
                val detected = TrackMatcher.detectTimingQuality(validated)
                val stored = TimingQuality.fromStored(timingQuality)
                val effectiveQuality = if (detected == TimingQuality.WORD || stored == TimingQuality.WORD && detected == TimingQuality.WORD) {
                    TimingQuality.WORD
                } else {
                    detected
                }
                val effectiveFormat = if (effectiveQuality == TimingQuality.WORD) {
                    LyricsFormat.fromStored(format).takeUnless { it == LyricsFormat.LRC || it == LyricsFormat.PLAIN }
                        ?: LyricsFormat.ENHANCED_LRC
                } else {
                    LyricsFormat.fromStored(format).takeUnless { it == LyricsFormat.PLAIN } ?: LyricsFormat.LRC
                }
                return LyricsResult.Synced(
                    lines = validated,
                    rawLrc = syncedLyrics,
                    fromCache = fromCache,
                    sourceName = providerName,
                    timingQuality = effectiveQuality,
                    format = effectiveFormat,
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

    private data class CandidateSynced(
        val lines: List<LyricLine>,
        val rawLrc: String,
        val providerName: String,
        val timingQuality: TimingQuality,
        val format: LyricsFormat,
    )

    companion object {
        const val MAX_DURATION_TOLERANCE_SEC = LrclibProvider.MAX_DURATION_TOLERANCE_SEC
        const val DEFAULT_PROVIDER_TIMEOUT_MS = 8_000L
        const val NEGATIVE_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    }
}
