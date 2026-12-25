package com.example.data.network

import com.squareup.moshi.Json
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Path
import retrofit2.http.Query

data class LrcRedSearchResponseDto(
    @Json(name = "hits") val hits: List<LrcRedHitDto>? = null,
)

data class LrcRedHitDto(
    @Json(name = "isrc") val isrc: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "artist") val artist: String? = null,
    @Json(name = "album") val album: String? = null,
    @Json(name = "year") val year: Int? = null,
    @Json(name = "duration") val duration: Double? = null,
    @Json(name = "cover") val cover: String? = null,
)

/**
 * Public API surface documented at https://lrc.red/docs:
 * - `GET /search.json?q=<query>`
 * - `GET /s/{ISRC}.ttml`
 */
interface LrcRedApi {

    @GET("search.json")
    @Headers("Accept: application/json")
    suspend fun search(
        @Query("q") query: String,
    ): Response<LrcRedSearchResponseDto>

    @GET("s/{isrc}.ttml")
    @Headers("Accept: application/ttml+xml, application/xml, text/xml;q=0.9, */*;q=0.5")
    suspend fun getTtmlByIsrc(
        @Path("isrc") isrc: String,
    ): Response<ResponseBody>
}
