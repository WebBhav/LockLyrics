package com.example.data.network

import com.squareup.moshi.Json
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

data class LyricsPlusSyllableDto(
    @Json(name = "time") val timeMs: Long? = null,
    @Json(name = "duration") val durationMs: Long? = null,
    @Json(name = "text") val text: String? = null,
)

data class LyricsPlusLineDto(
    @Json(name = "time") val timeMs: Long? = null,
    @Json(name = "duration") val durationMs: Long? = null,
    @Json(name = "text") val text: String? = null,
    @Json(name = "syllabus") val syllabus: List<LyricsPlusSyllableDto>? = null,
)

data class LyricsPlusMetadataDto(
    @Json(name = "provider") val provider: String? = null,
    @Json(name = "source") val source: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "artist") val artist: String? = null,
    @Json(name = "duration") val durationMs: Long? = null,
)

data class LyricsPlusResponseDto(
    @Json(name = "type") val type: String? = null,
    @Json(name = "metadata") val metadata: LyricsPlusMetadataDto? = null,
    @Json(name = "lyrics") val lyrics: List<LyricsPlusLineDto>? = null,
)

/**
 * Retrofit interface for the LyricsPlus v2 JSON API (`ibratabian17/LyricsPlus`, Apache-2.0).
 */
interface LyricsPlusApi {
    @GET("v2/lyrics/get")
    suspend fun getLyrics(
        @Query("title") title: String,
        @Query("artist") artist: String,
        @Query("album") album: String? = null,
        @Query("duration") durationSec: Int? = null,
        @Query("isrc") isrc: String? = null,
        @Query("source") source: String = "apple,lyricsplus,musixmatch,spotify",
    ): Response<LyricsPlusResponseDto>
}
