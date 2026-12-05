package com.example.domain.sync

import android.os.SystemClock
import com.example.data.lyrics.LyricsRepository
import com.example.data.lyrics.LyricsResult
import com.example.data.media.NowPlayingRepository
import com.example.data.model.NowPlaying
import com.example.data.settings.SettingsRepository
import com.example.domain.lyrics.LyricLine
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

data class SyncState(
    val nowPlaying: NowPlaying = NowPlaying.Empty,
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
)

@OptIn(ExperimentalCoroutinesApi::class)
class SyncEngine(
    nowPlayingRepository: NowPlayingRepository,
    private val lyricsRepository: LyricsRepository,
    settingsRepository: SettingsRepository,
    scope: CoroutineScope,
    private val elapsedRealtimeProvider: () -> Long = SystemClock::elapsedRealtime,
    private val tickIntervalMs: Long = DEFAULT_TICK_INTERVAL_MS,
) {

    private val refetchTrigger = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val trackKeyFlow = nowPlayingRepository.nowPlaying
        .map { track ->
            TrackKey(
                title = track.title,
                artist = track.artist,
                album = track.album,
                durationMs = track.durationMs,
            )
        }
        .distinctUntilChanged()

    private val lyricsFlow = combine(
        trackKeyFlow,
        refetchTrigger.onStart { emit(Unit) },
    ) { key, _ -> key }
        .flatMapLatest { key ->
            flow {
                if (key.title.isBlank()) {
                    emit(LyricsResult.Idle)
                } else {
                    emit(LyricsResult.Loading)
                    emit(
                        lyricsRepository.getLyrics(
                            title = key.title,
                            artist = key.artist,
                            album = key.album,
                            durationMs = key.durationMs,
                        )
                    )
                }
            }
        }

    private val offsetFlow = settingsRepository.settings
        .map { it.offsetMs }
        .distinctUntilChanged()

    private data class SyncInputs(
        val nowPlaying: NowPlaying,
        val lyricsResult: LyricsResult,
        val offsetMs: Int,
    )

    val syncState: StateFlow<SyncState> = combine(
        nowPlayingRepository.nowPlaying,
        lyricsFlow,
        offsetFlow,
    ) { nowPlaying, lyricsResult, offsetMs ->
        SyncInputs(nowPlaying, lyricsResult, offsetMs)
    }
        .flatMapLatest { inputs ->
            val syncedLines = (inputs.lyricsResult as? LyricsResult.Synced)?.lines.orEmpty()
            val plainLines = (inputs.lyricsResult as? LyricsResult.Plain)?.lines.orEmpty()

            flow {
                emit(computeState(inputs, syncedLines, plainLines, elapsedRealtimeProvider()))

                // Tick continuously at ~100ms only while actively playing a track
                while (inputs.nowPlaying.isPlaying && inputs.nowPlaying.hasTrack) {
                    delay(tickIntervalMs)
                    emit(computeState(inputs, syncedLines, plainLines, elapsedRealtimeProvider()))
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
        refetchTrigger.tryEmit(Unit)
    }

    private fun computeState(
        inputs: SyncInputs,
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
            lyricsResult = inputs.lyricsResult,
            lines = syncedLines,
            plainLines = plainLines,
            currentIndex = index,
            estimatedPositionMs = estimatedPos,
            offsetMs = inputs.offsetMs,
        )
    }

    companion object {
        const val DEFAULT_TICK_INTERVAL_MS = 100L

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
