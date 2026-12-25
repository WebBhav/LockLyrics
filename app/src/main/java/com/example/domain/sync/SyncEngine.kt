package com.example.domain.sync

import android.os.SystemClock
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsResult
import com.example.data.lyrics.SongOffsetRepository
import com.example.data.media.NowPlayingRepository
import com.example.data.model.NowPlaying
import com.example.data.settings.SettingsRepository
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricSanitizer
import com.example.domain.lyrics.PunctuationMode
import com.example.domain.lyrics.TitleCleaner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

data class SyncState(
    val nowPlaying: NowPlaying = NowPlaying.Empty,
    val songKey: String = "",
    val lyricsResult: LyricsResult = LyricsResult.Idle,
    val lines: List<LyricLine> = emptyList(),
    val plainLines: List<String> = emptyList(),
    val currentIndex: Int = -1,
    val estimatedPositionMs: Long = 0L,
    val offsetMs: Int = 0,
) {
    val isSynced: Boolean
        get() = lines.isNotEmpty()

    val isPlainOnly: Boolean
        get() = lines.isEmpty() && plainLines.isNotEmpty()

    val currentLine: LyricLine?
        get() = lines.getOrNull(currentIndex)

    val nextLine: LyricLine?
        get() = lines.getOrNull(currentIndex + 1)
}

private data class TrackKey(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val isrc: String = "",
) {
    val songKey: String
        get() = TitleCleaner.buildSongKey(title, artist, durationMs)
}

@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngine(
    nowPlayingRepository: NowPlayingRepository,
    private val lyricsRepository: LyricsRepository,
    settingsRepository: SettingsRepository,
    private val songOffsetRepository: SongOffsetRepository? = null,
    scope: CoroutineScope,
    private val elapsedRealtimeProvider: () -> Long = SystemClock::elapsedRealtime,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
) {

    private val refetchTrigger = MutableSharedFlow<RefetchRequest>(extraBufferCapacity = 1)

    private data class RefetchRequest(
        val targetSongKey: String? = null,
        val nonce: Long = 0L,
    )

    private var refetchCounter: Long = 0L
    private var lastConsumedForceNonce: Long = 0L

    private val trackKeyFlow = nowPlayingRepository.nowPlaying
        .map { track ->
            TrackKey(
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
                isrc = track.isrc,
            )
        }
        .distinctUntilChanged()

    private data class ProviderPrefs(
        val fallbackEnabled: Boolean,
        val enabledIds: Set<String>,
        val orderIds: List<String>,
    )

    private val providerPrefsFlow = settingsRepository.settings
        .map {
            ProviderPrefs(
                fallbackEnabled = it.fallbackLyricsEnabled,
                enabledIds = it.enabledProviders,
                orderIds = it.providerOrder,
            )
        }
        .distinctUntilChanged()

    private val lyricsFlow = combine(
        trackKeyFlow,
        providerPrefsFlow,
        refetchTrigger.onStart { emit(RefetchRequest(targetSongKey = null, nonce = 0L)) },
    ) { key, prefs, request ->
        Triple(key, prefs, request)
    }
        .flatMapLatest { (key, prefs, request) ->
            flow {
                if (key.title.isBlank()) {
                    emit(LyricsResult.Idle)
                } else {
                    val shouldForceRefresh = request.targetSongKey != null &&
                        request.targetSongKey == key.songKey &&
                        request.nonce != lastConsumedForceNonce
                    if (shouldForceRefresh) {
                        lastConsumedForceNonce = request.nonce
                    }
                    emit(LyricsResult.Loading)
                    emit(
                        lyricsRepository.getLyrics(
                            title = key.title,
                            artist = key.artist,
                            album = key.album,
                            durationMs = key.durationMs,
                            fallbackEnabled = prefs.fallbackEnabled,
                            forceRefresh = shouldForceRefresh,
                            isrc = key.isrc,
                            enabledProviderIds = prefs.enabledIds,
                            providerOrder = prefs.orderIds,
                        )
                    )
                }
            }
        }

    private val legacyGlobalOffsetFlow = settingsRepository.settings
        .map { it.legacyGlobalOffsetMs }
        .distinctUntilChanged()

    private val punctuationModeFlow = settingsRepository.settings
        .map { it.punctuationMode }
        .distinctUntilChanged()

    private val songKeyFlow = trackKeyFlow
        .map { it.songKey }
        .distinctUntilChanged()

    private val perSongOffsetFlow = songKeyFlow
        .flatMapLatest { songKey ->
            when {
                songKey.isBlank() -> flowOf(0)
                songOffsetRepository != null -> songOffsetRepository.observeOffsetMs(
                    songKey = songKey,
                    defaultFallbackFlow = legacyGlobalOffsetFlow,
                )
                else -> legacyGlobalOffsetFlow
            }
        }
        .distinctUntilChanged()

    private data class SyncInputs(
        val nowPlaying: NowPlaying,
        val songKey: String,
        val lyricsResult: LyricsResult,
        val offsetMs: Int,
        val punctuationMode: PunctuationMode,
    )

    val syncState: StateFlow<SyncState> = combine(
        nowPlayingRepository.nowPlaying,
        songKeyFlow,
        lyricsFlow,
        perSongOffsetFlow,
        punctuationModeFlow,
    ) { nowPlaying, songKey, lyricsResult, offsetMs, punctuationMode ->
        SyncInputs(nowPlaying, songKey, lyricsResult, offsetMs, punctuationMode)
    }
        .flatMapLatest { inputs ->
            // Single-point lyric sanitization: cache retains raw lyrics, while word timing,
            // full-lines view, in-app preview, and notifications all consume these cleaned lines.
            val sanitizedResult = sanitizeLyricsResult(inputs.lyricsResult, inputs.punctuationMode)
            val syncedLines = (sanitizedResult as? LyricsResult.Synced)?.lines.orEmpty()
            val plainLines = (sanitizedResult as? LyricsResult.Plain)?.lines.orEmpty()

            flow {
                emit(computeState(inputs, sanitizedResult, syncedLines, plainLines, elapsedRealtimeProvider()))

                // Tick continuously at ~100ms only while actively playing a track
                while (inputs.nowPlaying.isPlaying && inputs.nowPlaying.hasTrack) {
                    delay(tickIntervalMs)
                    emit(computeState(inputs, sanitizedResult, syncedLines, plainLines, elapsedRealtimeProvider()))
                }
            }
        }
        .distinctUntilChanged()
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = SyncState(),
        )

    fun refetchCurrentTrack() {
        refetchCounter++
        refetchTrigger.tryEmit(RefetchRequest(targetSongKey = null, nonce = refetchCounter))
    }

    /**
     * Clears the cached lyrics entry for the current song only and immediately refetches from
     * the configured providers.
     */
    fun retryCurrentTrack() {
        val currentKey = syncState.value.songKey.takeIf { it.isNotBlank() } ?: return
        refetchCounter++
        refetchTrigger.tryEmit(RefetchRequest(targetSongKey = currentKey, nonce = refetchCounter))
    }

    private fun computeState(
        inputs: SyncInputs,
        sanitizedResult: LyricsResult,
        syncedLines: List<LyricLine>,
        plainLines: List<String>,
        nowElapsedRealtime: Long,
    ): SyncState {
        val estimatedPos = estimatePositionMs(
            nowPlaying = inputs.nowPlaying,
            nowElapsedRealtime = nowElapsedRealtime,
        )
        val effectivePos = (estimatedPos + inputs.offsetMs).coerceAtLeast(0L)
        val index = if (syncedLines.isNotEmpty()) {
            findCurrentLineIndex(syncedLines, effectivePos)
        } else {
            -1
        }

        return SyncState(
            nowPlaying = inputs.nowPlaying,
            songKey = inputs.songKey,
            lyricsResult = sanitizedResult,
            lines = syncedLines,
            plainLines = plainLines,
            currentIndex = index,
            estimatedPositionMs = estimatedPos,
            offsetMs = inputs.offsetMs,
        )
    }

    companion object {
        const val DEFAULT_TICK_INTERVAL_MS = 100L

        internal fun sanitizeLyricsResult(
            result: LyricsResult,
            mode: PunctuationMode,
        ): LyricsResult {
            return when (result) {
                is LyricsResult.Synced -> {
                    val cleanedLines = result.lines.mapNotNull { line ->
                        if (line.words.isNotEmpty()) {
                            val cleanedWords = line.words.mapNotNull { word ->
                                val cleanedWordText = LyricSanitizer.clean(word.text, mode)
                                if (cleanedWordText.isNullOrBlank()) null else word.copy(text = cleanedWordText)
                            }
                            if (cleanedWords.isEmpty()) {
                                val fallbackText = LyricSanitizer.clean(line.text, mode)
                                if (fallbackText.isNullOrBlank()) null else line.copy(text = fallbackText, words = emptyList())
                            } else {
                                line.copy(
                                    text = cleanedWords.joinToString(" ") { it.text },
                                    words = cleanedWords,
                                )
                            }
                        } else {
                            val cleaned = LyricSanitizer.clean(line.text, mode)
                            if (cleaned.isNullOrBlank()) null else line.copy(text = cleaned)
                        }
                    }
                    result.copy(lines = cleanedLines)
                }

                is LyricsResult.Plain -> {
                    val cleanedLines = result.lines.mapNotNull { line ->
                        LyricSanitizer.clean(line, mode)?.takeIf { it.isNotBlank() }
                    }
                    result.copy(lines = cleanedLines)
                }

                else -> result
            }
        }

        /**
         * Estimates playback position as:
         * position + (elapsedRealtime - lastPositionUpdateTime) * playbackSpeed when playing.
         */
        fun estimatePositionMs(
            nowPlaying: NowPlaying,
            nowElapsedRealtime: Long,
        ): Long {
            if (!nowPlaying.hasTrack) return 0L
            val raw = if (nowPlaying.isPlaying && nowPlaying.lastPositionUpdateTime > 0L) {
                val deltaMs = (nowElapsedRealtime - nowPlaying.lastPositionUpdateTime).coerceAtLeast(0L)
                val speed = if (nowPlaying.playbackSpeed > 0f) nowPlaying.playbackSpeed else 1f
                nowPlaying.positionMs + (deltaMs * speed).toLong()
            } else {
                nowPlaying.positionMs
            }
            val nonNegative = raw.coerceAtLeast(0L)
            return if (nowPlaying.durationMs > 0L) {
                nonNegative.coerceAtMost(nowPlaying.durationMs)
            } else {
                nonNegative
            }
        }

        /**
         * Binary-searches a sorted list of [LyricLine]s for the largest index whose
         * [LyricLine.timeMs] is <= [positionMs]. Returns -1 if before the first line.
         */
        fun findCurrentLineIndex(
            lines: List<LyricLine>,
            positionMs: Long,
        ): Int {
            if (lines.isEmpty() || positionMs < lines.first().timeMs) return -1

            var low = 0
            var high = lines.lastIndex
            var result = -1

            while (low <= high) {
                val mid = (low + high) ushr 1
                if (lines[mid].timeMs <= positionMs) {
                    result = mid
                    low = mid + 1
                } else {
                    high = mid - 1
                }
            }
            return result
        }
    }
}
