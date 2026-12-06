package com.example.data.lyrics

import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibTrackDto
import com.example.domain.lyrics.LrcParser
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

data class TrackQuery(
    val cleanTitle: String,
    val cleanArtist: String,
    val album: String = "",
    val durationSec: Int = 0,
)

sealed interface ProviderResult {
    data class Synced(val lrcText: String) : ProviderResult
    data class PlainOnly(val text: String) : ProviderResult
    data object Instrumental : ProviderResult
    data object NotFound : ProviderResult
    data class Error(val reason: String) : ProviderResult
}

interface LyricsProvider {
    val name: String
    suspend fun fetch(q: TrackQuery): ProviderResult
}

/**
 * Primary lyrics provider backed by LRCLIB (`/api/get` with fallback to `/api/search` matching
 * the closest duration within 3.0 seconds).
 */
class LrclibProvider(
    private val api: LrcLibApi,
) : LyricsProvider {

    override val name: String = PROVIDER_NAME

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val result = runCatching {
            val matchedDto = fetchTrackDto(q)
            matchedDto?.toProviderResult() ?: ProviderResult.NotFound
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
            return ProviderResult.Error(error.message ?: "LRCLIB request failed")
        }
        return result.getOrDefault(ProviderResult.NotFound)
    }

    private suspend fun fetchTrackDto(q: TrackQuery): LrcLibTrackDto? {
        // /api/get requires track_name and artist_name; if artist is missing jump straight to search
        if (q.cleanArtist.isNotBlank()) {
            val getResponse = api.getLyrics(
                trackName = q.cleanTitle,
                artistName = q.cleanArtist,
                albumName = q.album.takeIf { it.isNotBlank() },
                duration = q.durationSec.takeIf { it > 0 },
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
                    throw IllegalStateException("HTTP ${getResponse.code()}")
                }
            }
        }

        val searchQuery = listOf(q.cleanTitle, q.cleanArtist)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val searchResponse = api.searchLyrics(query = searchQuery)
        if (!searchResponse.isSuccessful) {
            if (searchResponse.code() == 404) return null
            throw IllegalStateException("Search HTTP ${searchResponse.code()}")
        }

        val candidates = searchResponse.body().orEmpty()
        return pickBestSearchCandidate(candidates, q.durationSec)
    }

    internal fun pickBestSearchCandidate(
        candidates: List<LrcLibTrackDto>,
        targetDurationSec: Int,
    ): LrcLibTrackDto? {
        if (candidates.isEmpty()) return null

        val withContent = candidates.filter { dto ->
            !dto.syncedLyrics.isNullOrBlank() ||
                !dto.plainLyrics.isNullOrBlank() ||
                dto.instrumental == true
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

    companion object {
        const val PROVIDER_NAME = "LRCLIB"
        const val MAX_DURATION_TOLERANCE_SEC = 3.0
    }
}

/**
 * Fallback lyrics provider backed by LRCMux (`GET {base}/api/get` with LRCLIB-compatible query
 * parameters and JSON fields). Never throws; any unexpected response maps cleanly to
 * [ProviderResult.NotFound] or [ProviderResult.Error].
 */
class LrcMuxProvider(
    private val api: LrcLibApi,
) : LyricsProvider {

    override val name: String = PROVIDER_NAME

    override suspend fun fetch(q: TrackQuery): ProviderResult {
        if (q.cleanTitle.isBlank()) return ProviderResult.NotFound

        val result = runCatching {
            val response = api.getLyrics(
                trackName = q.cleanTitle,
                artistName = q.cleanArtist,
                albumName = q.album.takeIf { it.isNotBlank() },
                duration = q.durationSec.takeIf { it > 0 },
            )
            when {
                response.isSuccessful -> {
                    response.body()?.toProviderResult() ?: ProviderResult.NotFound
                }
                response.code() == 404 -> ProviderResult.NotFound
                else -> ProviderResult.Error("HTTP ${response.code()}")
            }
        }
        result.exceptionOrNull()?.let { error ->
            if (error is CancellationException) throw error
            return ProviderResult.Error(error.message ?: "LRCMux request failed")
        }
        return result.getOrDefault(ProviderResult.NotFound)
    }

    companion object {
        const val PROVIDER_NAME = "LRCMux"
        const val BASE_URL = "https://api.lrcmux.dev/"
    }
}

private fun LrcLibTrackDto.toProviderResult(): ProviderResult {
    val synced = syncedLyrics?.takeIf { it.isNotBlank() }
    if (synced != null && LrcParser.parse(synced).isNotEmpty()) {
        return ProviderResult.Synced(synced)
    }
    val plain = plainLyrics?.takeIf { it.isNotBlank() }
    if (plain != null) {
        return ProviderResult.PlainOnly(plain)
    }
    if (instrumental == true) {
        return ProviderResult.Instrumental
    }
    return ProviderResult.NotFound
}
