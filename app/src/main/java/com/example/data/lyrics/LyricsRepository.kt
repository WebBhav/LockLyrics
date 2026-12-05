package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibTrackDto
import com.example.domain.lyrics.LrcParser
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.TitleCleaner
import java.io.IOException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

sealed interface LyricsResult {
    data object Idle : LyricsResult
    data object Loading : LyricsResult

    data class Synced(
        val lines: List<LyricLine>,
        val rawLrc: String,
        val fromCache: Boolean,
    ) : LyricsResult

    data class Plain(
        val lines: List<String>,
        val rawPlain: String,
        val fromCache: Boolean,
    ) : LyricsResult

    data class NotFound(
        val instrumental: Boolean = false,
        val fromCache: Boolean = false,
    ) : LyricsResult

    data class Error(
        val message: String,
    ) : LyricsResult
}

class LyricsRepository(
    private val api: LrcLibApi,
    private val dao: LyricsDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {

    val cachedCount: Flow<Int> = dao.observeCount()

    suspend fun getLyrics(
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
    ): LyricsResult = withContext(ioDispatcher) {
        if (title.isBlank()) return@withContext LyricsResult.Idle

        val cleaned = TitleCleaner.clean(title = title, artist = artist, album = album)
        val durationSec = if (durationMs > 0L) (durationMs / 1000.0).roundToInt() else 0
        val cacheKey = TitleCleaner.buildCacheKey(
            title = cleaned.title,
            artist = cleaned.artist,
            durationSec = durationSec,
        )

        // 1. Check Room cache first (including cached NotFound markers)
        val cached = dao.getByKey(cacheKey)
        if (cached != null) {
            return@withContext cached.toLyricsResult(fromCache = true)
        }

        // 2. Query LRCLIB /api/get, falling back to /api/search on 404
        try {
            val matchedDto = fetchFromLrcLib(
                cleanedTitle = cleaned.title,
                cleanedArtist = cleaned.artist,
                cleanedAlbum = cleaned.album,
                durationSec = durationSec,
            )

            val entity = if (matchedDto == null) {
                LyricsCacheEntity(
                    cacheKey = cacheKey,
                    title = cleaned.title,
                    artist = cleaned.artist,
                    durationSec = durationSec,
                    syncedLyrics = null,
                    plainLyrics = null,
                    instrumental = false,
                    isNotFound = true,
                    fetchedAtMs = clockMs(),
                )
            } else {
                val synced = matchedDto.syncedLyrics?.takeIf { it.isNotBlank() }
                val plain = matchedDto.plainLyrics?.takeIf { it.isNotBlank() }
                val instrumental = matchedDto.instrumental == true
                val hasAnyLyrics = synced != null || plain != null
                LyricsCacheEntity(
                    cacheKey = cacheKey,
                    title = cleaned.title,
                    artist = cleaned.artist,
                    durationSec = durationSec,
                    syncedLyrics = synced,
                    plainLyrics = plain,
                    instrumental = instrumental,
                    isNotFound = !hasAnyLyrics,
                    fetchedAtMs = clockMs(),
                )
            }

            dao.upsert(entity)
            entity.toLyricsResult(fromCache = false)
        } catch (io: IOException) {
            LyricsResult.Error(io.message ?: "Network error while fetching lyrics")
        } catch (e: Exception) {
            LyricsResult.Error(e.message ?: "Unexpected error while fetching lyrics")
        }
    }

    suspend fun clearCache() = withContext(ioDispatcher) {
        dao.clearAll()
    }

    private suspend fun fetchFromLrcLib(
        cleanedTitle: String,
        cleanedArtist: String,
        cleanedAlbum: String,
        durationSec: Int,
    ): LrcLibTrackDto? {
        // /api/get requires track_name and artist_name; if artist is missing jump straight to search
        if (cleanedArtist.isNotBlank()) {
            val getResponse = api.getLyrics(
                trackName = cleanedTitle,
                artistName = cleanedArtist,
                albumName = cleanedAlbum.takeIf { it.isNotBlank() },
                duration = durationSec.takeIf { it > 0 },
            )
            when {
                getResponse.isSuccessful -> {
                    val body = getResponse.body()
                    if (body != null) return body
                }
                getResponse.code() == 404 -> {
                    // Fall through to /api/search below
                }
                else -> {
                    throw IOException("LRCLIB HTTP ${getResponse.code()}")
                }
            }
        }

        val searchQuery = listOf(cleanedTitle, cleanedArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val searchResponse = api.searchLyrics(query = searchQuery)
        if (!searchResponse.isSuccessful) {
            if (searchResponse.code() == 404) return null
            throw IOException("LRCLIB search HTTP ${searchResponse.code()}")
        }

        val candidates = searchResponse.body().orEmpty()
        return pickBestSearchCandidate(candidates, durationSec)
    }

    internal fun pickBestSearchCandidate(
        candidates: List<LrcLibTrackDto>,
        targetDurationSec: Int,
    ): LrcLibTrackDto? {
        if (candidates.isEmpty()) return null

        val withContent = candidates.filter { dto ->
            !dto.syncedLyrics.isNullOrBlank() || !dto.plainLyrics.isNullOrBlank() || dto.instrumental == true
        }
        if (withContent.isEmpty()) return null

        if (targetDurationSec <= 0) {
            return withContent.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                ?: withContent.first()
        }

        val withinTolerance = withContent.mapNotNull { dto ->
            val candidateDuration = dto.duration ?: return@mapNotNull null
            val delta = abs(candidateDuration - targetDurationSec.toDouble())
            if (delta <= MAX_DURATION_TOLERANCE_SEC) {
                dto to delta
            } else {
                null
            }
        }

        if (withinTolerance.isEmpty()) return null

        // Pick closest duration; prefer syncedLyrics if deltas are essentially equal
        return withinTolerance
            .sortedWith(
                compareBy<Pair<LrcLibTrackDto, Double>> { it.second }
                    .thenByDescending { !it.first.syncedLyrics.isNullOrBlank() }
            )
            .first()
            .first
    }

    private fun LyricsCacheEntity.toLyricsResult(fromCache: Boolean): LyricsResult {
        if (!syncedLyrics.isNullOrBlank()) {
            val parsed = LrcParser.parse(syncedLyrics)
            if (parsed.isNotEmpty()) {
                return LyricsResult.Synced(
                    lines = parsed,
                    rawLrc = syncedLyrics,
                    fromCache = fromCache,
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
                )
            }
        }

        return LyricsResult.NotFound(
            instrumental = instrumental,
            fromCache = fromCache,
        )
    }

    companion object {
        const val MAX_DURATION_TOLERANCE_SEC = 3.0
    }
}
