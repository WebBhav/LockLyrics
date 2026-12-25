@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.data.lyrics

import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.network.BetterLyricsApi
import com.example.data.network.BetterLyricsResponseDto
import com.example.data.network.LrcLibNetworkFactory
import com.example.data.network.LrcRedApi
import com.example.data.network.LrcRedHitDto
import com.example.data.network.LrcRedSearchResponseDto
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.TimingQuality
import com.example.domain.lyrics.TrackMatcher
import com.example.domain.lyrics.TtmlParser
import com.squareup.moshi.JsonDataException
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response as OkHttpResponse
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class NewLyricsProvidersTest {

    private val wordTtmlBareSeconds = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" lrc:timing="Word" xml:lang="en">
          <body dur="4:07.633">
            <div begin="14.865" end="21.592">
              <p begin="14.865" end="18.295"><span begin="14.865" end="15.273">Like</span> <span begin="15.273" end="15.526">the</span> <span begin="15.526" end="15.779">le</span><span begin="15.779" end="16.014">gend</span></p>
              <p begin="19.448" end="21.592"><span begin="19.448" end="19.818">All</span> <span begin="19.818" end="20.162">ends</span></p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    private val lineOnlyTtml = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:lrc="http://lrc.red/lyric-ttml-internal" lrc:timing="Line">
          <body>
            <div>
              <p begin="10.000" end="13.500">First line only</p>
              <p begin="14.000" end="17.500">Second line only</p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    private class FakeDao : LyricsDao {
        val store = LinkedHashMap<String, LyricsCacheEntity>()
        private val count = MutableStateFlow(0)
        override suspend fun getByKey(cacheKey: String): LyricsCacheEntity? = store[cacheKey]
        override fun observeCount(): Flow<Int> = count
        override suspend fun upsert(entity: LyricsCacheEntity) {
            store[entity.cacheKey] = entity
            count.value = store.size
        }
        override suspend fun deleteByKey(cacheKey: String) {
            store.remove(cacheKey)
            count.value = store.size
        }
        override suspend fun clearAll() {
            store.clear()
            count.value = 0
        }
    }

    private fun fakeOkHttpClient(handler: (okhttp3.Request) -> OkHttpResponse): OkHttpClient {
        return OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
    }

    private fun okhttpResponse(
        request: okhttp3.Request,
        code: Int,
        body: String = "",
        contentType: String = "application/json",
        location: String? = null,
    ): OkHttpResponse {
        return OkHttpResponse.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Test")
            .apply {
                if (location != null) header("Location", location)
            }
            .body(body.toResponseBody(contentType.toMediaType()))
            .build()
    }

    // --- TtmlParser bare seconds ---

    @Test
    fun `TtmlParser parses bare decimal seconds and merges syllables`() {
        val parsed = TtmlParser.parse(wordTtmlBareSeconds)
        assertEquals(TimingQuality.WORD, parsed.timingQuality)
        assertEquals(LyricsFormat.TTML, parsed.format)
        assertEquals(2, parsed.lines.size)

        val first = parsed.lines[0]
        assertEquals(14_865L, first.timeMs)
        assertEquals("Like the legend", first.text)
        assertEquals(3, first.words.size)
        assertEquals("legend", first.words[2].text)
        assertEquals(15_526L, first.words[2].startMs)
        assertEquals(16_014L, first.words[2].endMs)
    }

    @Test
    fun `TtmlParser keeps line-only TTML as LINE quality`() {
        val parsed = TtmlParser.parse(lineOnlyTtml)
        assertEquals(TimingQuality.LINE, parsed.timingQuality)
        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.lines.all { it.words.isEmpty() })
        assertEquals(10_000L, parsed.lines[0].timeMs)
    }

    // --- User-Agent configuration ---

    @Test
    fun `buildUserAgent omits empty project url and contact email without inventing values`() {
        assertEquals(
            "LockLyrics/1.0",
            LrcLibNetworkFactory.buildUserAgent("LockLyrics", "1.0", "", ""),
        )
        assertEquals(
            "LockLyrics/1.0 (https://example.org; dev@example.org)",
            LrcLibNetworkFactory.buildUserAgent("LockLyrics", "1.0", "https://example.org", "dev@example.org"),
        )
    }

    // --- lrc.red ---

    @Test
    fun `lrc red searches without ISRC selects exact version and parses word TTML`() = runTest {
        var searchedQuery = ""
        val fetchedIsrcs = mutableListOf<String>()
        val api = object : LrcRedApi {
            override suspend fun search(query: String): Response<LrcRedSearchResponseDto> {
                searchedQuery = query
                return Response.success(
                    LrcRedSearchResponseDto(
                        hits = listOf(
                            // Remix first in list — must be rejected for plain album query!
                            LrcRedHitDto(
                                isrc = "USQX91301322",
                                title = "Get Lucky (Daft Punk Remix)",
                                artist = "Daft Punk",
                                duration = 248.0,
                            ),
                            LrcRedHitDto(
                                isrc = "USQX91300108",
                                title = "Get Lucky",
                                artist = "Daft Punk, Pharrell Williams",
                                album = "Random Access Memories",
                                duration = 369.6,
                            ),
                            LrcRedHitDto(
                                isrc = "USQX91300809",
                                title = "Get Lucky [Radio Edit]",
                                artist = "Daft Punk",
                                duration = 248.4,
                            ),
                        )
                    )
                )
            }

            override suspend fun getTtmlByIsrc(isrc: String): Response<ResponseBody> {
                fetchedIsrcs.add(isrc)
                return Response.success(wordTtmlBareSeconds.toResponseBody("application/ttml+xml".toMediaType()))
            }
        }

        val provider = LrcRedProvider(api)
        val result = provider.fetch(
            TrackQuery(
                cleanTitle = "Get Lucky",
                cleanArtist = "Daft Punk",
                album = "Random Access Memories",
                durationSec = 248,
            )
        )

        assertEquals("Get Lucky Daft Punk", searchedQuery)
        assertEquals(listOf("USQX91300809"), fetchedIsrcs)
        assertTrue(result is ProviderResult.Synced)
        result as ProviderResult.Synced
        assertEquals(TimingQuality.WORD, result.timingQuality)
        assertEquals(LyricsFormat.TTML, result.format)
        assertEquals("lrc.red", result.resolvedSourceName)
        assertEquals("https://lrc.red", result.attributionUrl)
        assertEquals("https://lrc.red/s/USQX91300809.ttml", result.canonicalUrl)
    }

    @Test
    fun `lrc red tries direct ISRC first and falls back to search on 404`() = runTest {
        val calls = mutableListOf<String>()
        val api = object : LrcRedApi {
            override suspend fun search(query: String): Response<LrcRedSearchResponseDto> {
                calls.add("search:$query")
                return Response.success(
                    LrcRedSearchResponseDto(
                        hits = listOf(
                            LrcRedHitDto(
                                isrc = "USQX91300809",
                                title = "Get Lucky",
                                artist = "Daft Punk",
                                duration = 248.0,
                            )
                        )
                    )
                )
            }

            override suspend fun getTtmlByIsrc(isrc: String): Response<ResponseBody> {
                calls.add("ttml:$isrc")
                return if (isrc == "USMIS0012345") {
                    Response.error(404, "".toResponseBody("text/plain".toMediaType()))
                } else {
                    Response.success(lineOnlyTtml.toResponseBody("application/ttml+xml".toMediaType()))
                }
            }
        }

        val provider = LrcRedProvider(api)
        val res = provider.fetch(
            TrackQuery(
                cleanTitle = "Get Lucky",
                cleanArtist = "Daft Punk",
                durationSec = 248,
                isrc = "us-mis-0012345",
            )
        )
        assertTrue(res is ProviderResult.Synced)
        assertEquals(TimingQuality.LINE, (res as ProviderResult.Synced).timingQuality)
        assertEquals(listOf("ttml:USMIS0012345", "search:Get Lucky Daft Punk", "ttml:USQX91300809"), calls)
    }

    @Test
    fun `lrc red rejects remix hit when query is non-remix without duration`() {
        val api = object : LrcRedApi {
            override suspend fun search(query: String) = Response.success(LrcRedSearchResponseDto(emptyList()))
            override suspend fun getTtmlByIsrc(isrc: String) = Response.error<ResponseBody>(404, "".toResponseBody("text/plain".toMediaType()))
        }
        val provider = LrcRedProvider(api)
        val hit = provider.selectBestHit(
            hits = listOf(
                LrcRedHitDto(isrc = "USQX91301322", title = "Get Lucky (Remix)", artist = "Daft Punk", duration = 300.0),
                LrcRedHitDto(isrc = "USQX91309999", title = "Get Lucky (Live)", artist = "Daft Punk", duration = 300.0),
            ),
            q = TrackQuery(cleanTitle = "Get Lucky", cleanArtist = "Daft Punk", durationSec = 0),
        )
        assertNull(hit)
    }

    @Test
    fun `lrc red handles 429 and malformed TTML gracefully`() = runTest {
        val rateLimitApi = object : LrcRedApi {
            override suspend fun search(query: String) =
                Response.error<LrcRedSearchResponseDto>(429, "".toResponseBody("text/plain".toMediaType()))
            override suspend fun getTtmlByIsrc(isrc: String) =
                Response.error<ResponseBody>(429, "".toResponseBody("text/plain".toMediaType()))
        }
        val rateRes = LrcRedProvider(rateLimitApi).fetch(TrackQuery("Song", "Artist"))
        assertTrue(rateRes is ProviderResult.Error)
        assertTrue((rateRes as ProviderResult.Error).reason.contains("429"))

        val malformedApi = object : LrcRedApi {
            override suspend fun search(query: String) = Response.success(
                LrcRedSearchResponseDto(listOf(LrcRedHitDto(isrc = "USQX91300809", title = "Song", artist = "Artist")))
            )
            override suspend fun getTtmlByIsrc(isrc: String) =
                Response.success("<broken".toResponseBody("application/ttml+xml".toMediaType()))
        }
        val malformedRes = LrcRedProvider(malformedApi).fetch(TrackQuery("Song", "Artist"))
        assertTrue(malformedRes is ProviderResult.Error)
    }

    // --- BiniLyrics ---

    @Test
    fun `BiniLyrics follows redirect to lrc red deduplicates TTML cache and applies lrc red attribution`() = runTest {
        var ttmlFetchCount = 0
        val sharedCache = TtmlDocumentCache()
        val client = fakeOkHttpClient { req ->
            when {
                req.url.host == "lyrics-api.binimum.org" -> okhttpResponse(
                    request = req,
                    code = 307,
                    location = "https://lrc.red/api/v1?track=Get%20Lucky&artist=Daft%20Punk&duration=248",
                )
                req.url.host == "lrc.red" && req.url.encodedPath == "/api/v1" -> okhttpResponse(
                    request = req,
                    code = 200,
                    body = """
                        {
                          "total": 2,
                          "source": "HIT-LRC-RED",
                          "results": [
                            {
                              "id": "USQX91301322",
                              "isrc": "USQX91301322",
                              "track_name": "Get Lucky [Daft Punk Remix]",
                              "artist_name": "Daft Punk",
                              "duration": 248,
                              "timing_type": "word",
                              "lyricsUrl": "https://lrc.red/s/USQX91301322.ttml"
                            },
                            {
                              "id": "USQX91300809",
                              "isrc": "USQX91300809",
                              "track_name": "Get Lucky [Radio Edit]",
                              "artist_name": "Daft Punk",
                              "duration": 248,
                              "timing_type": "word",
                              "lyricsUrl": "https://lrc.red/s/USQX91300809.ttml"
                            }
                          ]
                        }
                    """.trimIndent(),
                )
                req.url.host == "lrc.red" && req.url.encodedPath == "/s/USQX91300809.ttml" -> {
                    ttmlFetchCount++
                    okhttpResponse(request = req, code = 200, body = wordTtmlBareSeconds, contentType = "application/ttml+xml")
                }
                else -> okhttpResponse(request = req, code = 404)
            }
        }

        val bini = BiniLyricsProvider(client = client, ttmlCache = sharedCache)
        val res1 = bini.fetch(TrackQuery("Get Lucky", "Daft Punk", durationSec = 248))
        assertTrue(res1 is ProviderResult.Synced)
        res1 as ProviderResult.Synced
        assertEquals("BiniLyrics · lrc.red", res1.resolvedSourceName)
        assertEquals("https://lrc.red", res1.attributionUrl)
        assertEquals(TimingQuality.WORD, res1.timingQuality)
        assertEquals(1, ttmlFetchCount)

        // Second lookup from lrc.red for the same canonical URL reuses TtmlDocumentCache (no duplicate download)
        val lrcRedApi = object : LrcRedApi {
            override suspend fun search(query: String) = Response.success(
                LrcRedSearchResponseDto(listOf(LrcRedHitDto(isrc = "USQX91300809", title = "Get Lucky", artist = "Daft Punk", duration = 248.0)))
            )
            override suspend fun getTtmlByIsrc(isrc: String): Response<ResponseBody> {
                ttmlFetchCount++
                return Response.success(wordTtmlBareSeconds.toResponseBody("application/ttml+xml".toMediaType()))
            }
        }
        val res2 = LrcRedProvider(lrcRedApi, sharedCache).fetch(TrackQuery("Get Lucky", "Daft Punk", durationSec = 248))
        assertTrue(res2 is ProviderResult.Synced)
        assertEquals(1, ttmlFetchCount)
    }

    @Test
    fun `BiniLyrics blocks untrusted lyricsUrl and unsafe redirect targets`() = runTest {
        val evilLyricsUrlClient = fakeOkHttpClient { req ->
            okhttpResponse(
                request = req,
                code = 200,
                body = """
                    {
                      "total": 1,
                      "source": "CUSTOM",
                      "results": [
                        {
                          "track_name": "Song",
                          "artist_name": "Artist",
                          "duration": 180,
                          "lyricsUrl": "http://127.0.0.1/secret.ttml"
                        }
                      ]
                    }
                """.trimIndent(),
            )
        }
        val res1 = BiniLyricsProvider(evilLyricsUrlClient).fetch(TrackQuery("Song", "Artist", durationSec = 180))
        assertTrue(res1 is ProviderResult.Error)
        assertTrue((res1 as ProviderResult.Error).reason.contains("untrusted", ignoreCase = true))

        val evilRedirectClient = fakeOkHttpClient { req ->
            okhttpResponse(request = req, code = 307, location = "https://evil.example.com/api")
        }
        val res2 = BiniLyricsProvider(evilRedirectClient).fetch(TrackQuery("Song", "Artist", durationSec = 180))
        assertTrue(res2 is ProviderResult.Error)
        assertTrue((res2 as ProviderResult.Error).reason.contains("unsafe redirect", ignoreCase = true))
    }

    // --- BetterLyrics ---

    @Test
    fun `BetterLyrics parses cached 200 ttml with word timing`() = runTest {
        val api = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                Response.success(BetterLyricsResponseDto(ttml = wordTtmlBareSeconds))
        }
        val res = BetterLyricsProvider(api).fetch(TrackQuery("Blinding Lights", "The Weeknd", "After Hours", 200))
        assertTrue(res is ProviderResult.Synced)
        res as ProviderResult.Synced
        assertEquals(TimingQuality.WORD, res.timingQuality)
        assertEquals(LyricsFormat.TTML, res.format)
        assertEquals("BetterLyrics", res.resolvedSourceName)
        assertEquals("https://docs.betterlyrics.org/", res.attributionUrl)
    }

    @Test
    fun `BetterLyrics returns honest 401 error and repository falls back without negative caching`() = runTest {
        val dao = FakeDao()
        val betterApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                Response.error<BetterLyricsResponseDto>(401, """{"error":"API key required"}""".toResponseBody("application/json".toMediaType()))
        }
        val betterProvider = BetterLyricsProvider(betterApi)
        val directRes = betterProvider.fetch(TrackQuery("Song", "Artist", "Album", 200))
        assertTrue(directRes is ProviderResult.Error)
        directRes as ProviderResult.Error
        assertTrue(directRes.requiresAuth)
        assertEquals(BetterLyricsProvider.AUTH_REQUIRED_MESSAGE, directRes.reason)

        // Fallback succeeds -> returns fallback source
        val fallback = object : LyricsProvider {
            override val id = "lrclib"
            override val name = "LRCLIB"
            override suspend fun fetch(q: TrackQuery) =
                ProviderResult.Synced("[00:05.00]Fallback line", LyricsFormat.LRC, TimingQuality.LINE)
        }
        val repo = LyricsRepository(
            providers = listOf(betterProvider, fallback),
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val synced = repo.getLyrics(
            title = "Song",
            artist = "Artist",
            album = "Album",
            durationMs = 200_000L,
            providerOrder = listOf("betterlyrics", "lrclib"),
            enabledProviderIds = setOf("betterlyrics", "lrclib"),
        )
        assertTrue(synced is LyricsResult.Synced)
        assertEquals("LRCLIB", (synced as LyricsResult.Synced).sourceName)

        // 401 + NotFound from next provider -> MUST NOT negative-cache as "no lyrics"
        val dao2 = FakeDao()
        val notFoundProvider = object : LyricsProvider {
            override val id = "lrclib"
            override val name = "LRCLIB"
            override suspend fun fetch(q: TrackQuery) = ProviderResult.NotFound
        }
        val repo2 = LyricsRepository(
            providers = listOf(betterProvider, notFoundProvider),
            dao = dao2,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        repo2.getLyrics(
            title = "Uncached",
            artist = "Artist",
            durationMs = 200_000L,
            providerOrder = listOf("betterlyrics", "lrclib"),
            enabledProviderIds = setOf("betterlyrics", "lrclib"),
        )
        assertTrue(dao2.store.isEmpty())
    }

    @Test
    fun `BetterLyrics handles timeout, malformed json, 404, 429, and rethrows cancellation`() = runTest {
        val timeoutApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                throw SocketTimeoutException("read timed out")
        }
        assertTrue(BetterLyricsProvider(timeoutApi).fetch(TrackQuery("A", "B")) is ProviderResult.Error)

        val badJsonApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                throw JsonDataException("bad json")
        }
        assertTrue(BetterLyricsProvider(badJsonApi).fetch(TrackQuery("A", "B")) is ProviderResult.Error)

        val ioApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                throw IOException("offline")
        }
        assertTrue(BetterLyricsProvider(ioApi).fetch(TrackQuery("A", "B")) is ProviderResult.Error)

        val notFoundApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                Response.error<BetterLyricsResponseDto>(404, "".toResponseBody("text/plain".toMediaType()))
        }
        assertEquals(ProviderResult.NotFound, BetterLyricsProvider(notFoundApi).fetch(TrackQuery("A", "B")))

        val rateLimitApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                Response.error<BetterLyricsResponseDto>(429, "".toResponseBody("text/plain".toMediaType()))
        }
        val rateRes = BetterLyricsProvider(rateLimitApi).fetch(TrackQuery("A", "B"))
        assertTrue(rateRes is ProviderResult.Error && rateRes.reason.contains("429"))

        val cancelApi = object : BetterLyricsApi {
            override suspend fun getLyrics(song: String, artist: String, album: String?, durationSec: Int?) =
                throw CancellationException("track changed")
        }
        var cancelled = false
        try {
            BetterLyricsProvider(cancelApi).fetch(TrackQuery("A", "B"))
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `LyricsCatalog exposes lrc red, BiniLyrics, BetterLyrics as available and Portato separately`() {
        val availableIds = LyricsCatalog.availableDescriptors.map { it.id }.toSet()
        assertTrue(LyricsProviderIds.LRC_RED in availableIds)
        assertTrue(LyricsProviderIds.BINI_LYRICS in availableIds)
        assertTrue(LyricsProviderIds.BETTER_LYRICS in availableIds)

        val unavailableIds = LyricsCatalog.unavailableDescriptors.map { it.id }.toSet()
        assertTrue(LyricsProviderIds.PORTATO in unavailableIds)
        assertFalse(LyricsProviderIds.PORTATO in availableIds)

        // Attribution check
        assertEquals("https://lrc.red", LyricsCatalog.attributionForSourceName("BiniLyrics · lrc.red")?.second)
        assertEquals("https://lrc.red", LyricsCatalog.attributionForSourceName("lrc.red")?.second)
        assertEquals("https://docs.betterlyrics.org/", LyricsCatalog.attributionForSourceName("BetterLyrics")?.second)

        // Existing order is preserved and new sources are appended
        val migrated = LyricsCatalog.normalizeOrder(listOf("lyricsplus", "lrclib", "lrcmux"))
        assertEquals(listOf("lyricsplus", "lrclib", "lrcmux"), migrated.take(3))
        assertTrue(migrated.containsAll(listOf("lrc_red", "betterlyrics", "binilyrics")))
    }

    @Test
    fun `TrackMatcher normalizes and validates ISRC safely`() {
        assertEquals("USQX91300809", TrackMatcher.normalizeIsrc("us-qx9-1300809"))
        assertNull(TrackMatcher.normalizeIsrc("not-an-isrc"))
        assertNotNull("https://lrc.red/s/USQX91300809.ttml".toHttpUrl())
    }
}
