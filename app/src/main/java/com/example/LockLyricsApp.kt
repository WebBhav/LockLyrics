package com.example

import android.app.Application
import com.example.data.local.LyricsDatabase
import com.example.data.lyrics.BetterLyricsProvider
import com.example.data.lyrics.BiniLyricsProvider
import com.example.data.lyrics.LrcMuxProvider
import com.example.data.lyrics.LrcRedProvider
import com.example.data.lyrics.LrclibProvider
import com.example.data.lyrics.LyricsPlusProvider
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.lyrics.TtmlDocumentCache
import com.example.data.media.ControlsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.network.BetterLyricsApi
import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibNetworkFactory
import com.example.data.network.LrcRedApi
import com.example.data.network.LyricsPlusApi
import com.example.data.settings.SettingsRepository
import com.example.domain.sync.SyncEngine
import com.example.util.CrashLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(application: Application) {
    private val appContext = application.applicationContext

    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext)
    }
    val nowPlayingRepository: NowPlayingRepository by lazy {
        NowPlayingRepository()
    }
    val controlsRepository: ControlsRepository by lazy {
        ControlsRepository()
    }
    val lyricsDatabase: LyricsDatabase by lazy {
        LyricsDatabase.create(appContext)
    }
    val ttmlDocumentCache: TtmlDocumentCache by lazy {
        TtmlDocumentCache()
    }
    val lrcLibApi: LrcLibApi by lazy {
        LrcLibNetworkFactory.createApi(LrcLibNetworkFactory.LRCLIB_BASE_URL)
    }
    val lrcMuxApi: LrcLibApi by lazy {
        LrcLibNetworkFactory.createApi(LrcLibNetworkFactory.LRCMUX_BASE_URL)
    }
    val lyricsPlusPrimaryApi: LyricsPlusApi by lazy {
        LrcLibNetworkFactory.createLyricsPlusApi(LrcLibNetworkFactory.LYRICSPLUS_PRIMARY_BASE_URL)
    }
    val lyricsPlusMirrorApi: LyricsPlusApi by lazy {
        LrcLibNetworkFactory.createLyricsPlusApi(LrcLibNetworkFactory.LYRICSPLUS_MIRROR_BASE_URL)
    }
    val lrcRedApi: LrcRedApi by lazy {
        LrcLibNetworkFactory.createLrcRedApi(LrcLibNetworkFactory.LRC_RED_BASE_URL)
    }
    val betterLyricsApi: BetterLyricsApi by lazy {
        LrcLibNetworkFactory.createBetterLyricsApi(LrcLibNetworkFactory.BETTER_LYRICS_BASE_URL)
    }
    val lyricsRepository: LyricsRepository by lazy {
        LyricsRepository(
            providers = listOf(
                LyricsPlusProvider(listOf(lyricsPlusPrimaryApi, lyricsPlusMirrorApi)),
                LrcRedProvider(lrcRedApi, ttmlDocumentCache),
                BetterLyricsProvider(betterLyricsApi),
                BiniLyricsProvider(
                    client = LrcLibNetworkFactory.createSafeRedirectOkHttpClient(),
                    ttmlCache = ttmlDocumentCache,
                ),
                LrclibProvider(lrcLibApi),
                LrcMuxProvider(lrcMuxApi),
            ),
            dao = lyricsDatabase.lyricsDao(),
        )
    }
    val songOffsetRepository: SongOffsetRepository by lazy {
        SongOffsetRepository(
            dao = lyricsDatabase.songOffsetDao(),
        )
    }
    val syncEngine: SyncEngine by lazy {
        SyncEngine(
            nowPlayingRepository = nowPlayingRepository,
            lyricsRepository = lyricsRepository,
            settingsRepository = settingsRepository,
            songOffsetRepository = songOffsetRepository,
            scope = appScope,
        )
    }
}

class LockLyricsApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
