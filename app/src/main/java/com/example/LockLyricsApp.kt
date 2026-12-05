package com.example

import android.app.Application
import com.example.data.local.LyricsDatabase
import com.example.data.lyrics.LyricsRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.network.LrcLibNetworkFactory
import com.example.data.settings.SettingsRepository
import com.example.domain.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(application: Application) {
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settingsRepository: SettingsRepository = SettingsRepository(application.applicationContext)
    val nowPlayingRepository: NowPlayingRepository = NowPlayingRepository()
    val lyricsDatabase: LyricsDatabase = LyricsDatabase.create(application.applicationContext)
    val lrcLibApi = LrcLibNetworkFactory.createApi()
    val lyricsRepository: LyricsRepository = LyricsRepository(
        api = lrcLibApi,
        dao = lyricsDatabase.lyricsDao(),
    )
    val syncEngine: SyncEngine = SyncEngine(
        nowPlayingRepository = nowPlayingRepository,
        lyricsRepository = lyricsRepository,
        settingsRepository = settingsRepository,
        scope = appScope,
    )
}

class LockLyricsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
