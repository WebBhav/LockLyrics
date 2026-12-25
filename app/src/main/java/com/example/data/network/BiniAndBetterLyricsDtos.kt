package com.example.data.network

import com.squareup.moshi.Json

data class BiniLyricsResponseDto(
    @Json(name = "total") val total: Int? = null,
    @Json(name = "source") val source: String? = null,
    @Json(name = "results") val results: List<BiniLyricsCandidateDto>? = null,
)

data class BiniLyricsCandidateDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "isrc") val isrc: String? = null,
    @Json(name = "track_name") val trackName: String? = null,
    @Json(name = "artist_name") val artistName: String? = null,
    @Json(name = "album_name") val albumName: String? = null,
    @Json(name = "duration") val duration: Double? = null,
    @Json(name = "timing_type") val timingType: String? = null,
    @Json(name = "lyricsUrl") val lyricsUrl: String? = null,
)

data class BetterLyricsResponseDto(
    @Json(name = "ttml") val ttml: String? = null,
)
