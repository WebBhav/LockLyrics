package com.example.data.network

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.util.concurrent.TimeUnit
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

object LrcLibNetworkFactory {

    const val LRCLIB_BASE_URL = "https://lrclib.net/"
    const val LRCMUX_BASE_URL = "https://api.lrcmux.dev/"
    const val LYRICSPLUS_PRIMARY_BASE_URL = "https://lyricsplus.prjktla.workers.dev/"
    const val LYRICSPLUS_MIRROR_BASE_URL = "https://lyricsplus.binimum.org/"
    const val LRC_RED_BASE_URL = "https://lrc.red/"
    const val BINI_LYRICS_BASE_URL = "https://lyrics-api.binimum.org/"
    const val BETTER_LYRICS_BASE_URL = "https://api.betterlyrics.org/"

    /**
     * Configurable app identity sent in HTTP User-Agent headers (required by LRCLIB and lrc.red).
     * Provide your real project URL and contact email here before publishing.
     */
    const val APP_NAME = "LockLyrics"
    const val APP_VERSION = "1.0"
    @Volatile var projectUrl: String = ""
    @Volatile var contactEmail: String = ""

    val USER_AGENT: String
        get() = buildUserAgent(
            appName = APP_NAME,
            appVersion = APP_VERSION,
            projectUrl = projectUrl,
            contactEmail = contactEmail,
        )

    fun buildUserAgent(
        appName: String,
        appVersion: String,
        projectUrl: String,
        contactEmail: String,
    ): String {
        val details = listOf(projectUrl.trim(), contactEmail.trim())
            .filter { it.isNotEmpty() }
            .joinToString("; ")
        return if (details.isNotEmpty()) {
            "$appName/$appVersion ($details)"
        } else {
            "$appName/$appVersion"
        }
    }

    fun createMoshi(): Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    fun createOkHttpClient(
        defaultAccept: String? = "application/json",
        followRedirects: Boolean = true,
        publicOnlyDns: Boolean = false,
    ): OkHttpClient {
        val userAgentInterceptor = Interceptor { chain ->
            val builder = chain.request()
                .newBuilder()
                .header("User-Agent", USER_AGENT)
            if (chain.request().header("Accept") == null && !defaultAccept.isNullOrBlank()) {
                builder.header("Accept", defaultAccept)
            }
            chain.proceed(builder.build())
        }

        return OkHttpClient.Builder()
            .addInterceptor(userAgentInterceptor)
            .followRedirects(followRedirects)
            .followSslRedirects(followRedirects)
            .apply {
                if (publicOnlyDns) {
                    dns(SafeLyricsUrlValidator.publicOnlyDns())
                }
            }
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private fun createRetrofit(
        baseUrl: String,
        defaultAccept: String? = "application/json",
        followRedirects: Boolean = true,
        publicOnlyDns: Boolean = false,
    ): Retrofit {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"

        return Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(
                createOkHttpClient(
                    defaultAccept = defaultAccept,
                    followRedirects = followRedirects,
                    publicOnlyDns = publicOnlyDns,
                )
            )
            .addConverterFactory(MoshiConverterFactory.create(createMoshi()))
            .build()
    }

    fun createApi(baseUrl: String = LRCLIB_BASE_URL): LrcLibApi {
        return createRetrofit(baseUrl).create(LrcLibApi::class.java)
    }

    fun createLyricsPlusApi(baseUrl: String = LYRICSPLUS_PRIMARY_BASE_URL): LyricsPlusApi {
        return createRetrofit(baseUrl).create(LyricsPlusApi::class.java)
    }

    fun createLrcRedApi(baseUrl: String = LRC_RED_BASE_URL): LrcRedApi {
        return createRetrofit(
            baseUrl = baseUrl,
            defaultAccept = null,
            followRedirects = false,
            publicOnlyDns = true,
        ).create(LrcRedApi::class.java)
    }

    fun createBetterLyricsApi(baseUrl: String = BETTER_LYRICS_BASE_URL): BetterLyricsApi {
        return createRetrofit(
            baseUrl = baseUrl,
            defaultAccept = "application/json",
            followRedirects = false,
            publicOnlyDns = true,
        ).create(BetterLyricsApi::class.java)
    }

    fun createSafeRedirectOkHttpClient(): OkHttpClient {
        return createOkHttpClient(
            defaultAccept = null,
            followRedirects = false,
            publicOnlyDns = true,
        )
    }
}
