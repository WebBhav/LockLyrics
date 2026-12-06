package com.example

import android.app.Application
import com.example.data.local.LyricsDatabase
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.media.ControlsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.network.LrcLibApi
import com.example.data.network.LrcLibNetworkFactory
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
    val lrcLibApi: LrcLibApi by lazy {
        LrcLibNetworkFactory.createApi()
    }
    val lyricsRepository: LyricsRepository by lazy {
        LyricsRepository(
            api = lrcLibApi,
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
