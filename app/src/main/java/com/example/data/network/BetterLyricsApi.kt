package com.example.data.network

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query

/**
 * Public cache endpoint documented at https://docs.betterlyrics.org/:
 * `GET https://api.betterlyrics.org/getLyrics?s=<title>&a=<artist>&al=<album>&d=<durationSec>`
 *
 * Cached hits return HTTP 200 `{ "ttml": "..." }` without an API key; uncached queries return
 * HTTP 401 requiring authorization.
 */
interface BetterLyricsApi {

    @GET("getLyrics")
    @Headers("Accept: application/json")
    suspend fun getLyrics(
        @Query("s") song: String,
        @Query("a") artist: String,
        @Query("al") album: String? = null,
        @Query("d") durationSec: Int? = null,
    ): Response<BetterLyricsResponseDto>
}
