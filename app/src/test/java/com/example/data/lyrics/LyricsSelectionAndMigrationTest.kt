@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.example.data.lyrics

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LyricsCacheEntity
import com.example.data.local.LyricsDao
import com.example.data.local.LyricsDatabase
import com.example.data.network.LyricsPlusApi
import com.example.data.network.LyricsPlusLineDto
import com.example.data.network.LyricsPlusMetadataDto
import com.example.data.network.LyricsPlusResponseDto
import com.example.data.network.LyricsPlusSyllableDto
import com.example.domain.lyrics.LyricLine
import com.example.domain.lyrics.LyricWord
import com.example.domain.lyrics.LyricsFormat
import com.example.domain.lyrics.TimingQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LyricsSelectionAndMigrationTest {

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

    private class StubProvider(
        override val id: String,
        override val name: String,
        override val supportsWordTiming: Boolean,
        private val block: suspend (TrackQuery) -> ProviderResult,
    ) : LyricsProvider {
        var calls = 0
        override suspend fun fetch(q: TrackQuery): ProviderResult {
            calls++
            return block(q)
        }
    }

    @Test
    fun `prefers WORD timing over higher-priority LINE timing`() = runTest {
        val dao = FakeDao()
        val lineProvider = StubProvider("lrclib", "LRCLIB", supportsWordTiming = false) {
            ProviderResult.Synced("[00:05.00]Line only", LyricsFormat.LRC, TimingQuality.LINE)
        }
        val wordProvider = StubProvider("lyricsplus", "LyricsPlus", supportsWordTiming = true) {
            val lines = listOf(
                LyricLine(
                    timeMs = 5_000L,
                    text = "Word timed",
                    endTimeMs = 6_200L,
                    words = listOf(
                        LyricWord("Word", 5_000L, 5_500L),
                        LyricWord("timed", 5_500L, 6_200L),
                    ),
                )
            )
            ProviderResult.Synced(
                lrcText = "[00:05.00]<00:05.00>Word <00:05.50>timed<00:06.20>",
                format = LyricsFormat.ENHANCED_LRC,
                timingQuality = TimingQuality.WORD,
                parsedLines = lines,
            )
        }

        val repo = LyricsRepository(
            providers = listOf(lineProvider, wordProvider),
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics(
            title = "Track",
            artist = "Artist",
            durationMs = 180_000L,
            providerOrder = listOf("lrclib", "lyricsplus"),
            enabledProviderIds = setOf("lrclib", "lyricsplus"),
        )

        assertTrue(result is LyricsResult.Synced)
        result as LyricsResult.Synced
        assertEquals("LyricsPlus", result.sourceName)
        assertEquals(TimingQuality.WORD, result.timingQuality)
        assertTrue(result.isWordTimingReal)
        assertEquals(2, result.lines.single().words.size)

        // Verify cached entry round-trips real word timing without network calls
        val cached = repo.getLyrics(
            title = "Track",
            artist = "Artist",
            durationMs = 180_000L,
            providerOrder = listOf("lrclib", "lyricsplus"),
            enabledProviderIds = setOf("lrclib", "lyricsplus"),
        ) as LyricsResult.Synced
        assertTrue(cached.fromCache)
        assertEquals(TimingQuality.WORD, cached.timingQuality)
        assertEquals(2, cached.lines.single().words.size)
        assertEquals(1, lineProvider.calls)
        assertEquals(1, wordProvider.calls)
    }

    @Test
    fun `respects user priority order when timing quality ties`() = runTest {
        val dao = FakeDao()
        val p1 = StubProvider("p1", "One", supportsWordTiming = true) {
            ProviderResult.Synced(
                "[00:01.00]From one",
                LyricsFormat.LRC,
                TimingQuality.LINE,
            )
        }
        val p2 = StubProvider("p2", "Two", supportsWordTiming = true) {
            ProviderResult.Synced(
                "[00:01.00]From two",
                LyricsFormat.LRC,
                TimingQuality.LINE,
            )
        }
        val repo = LyricsRepository(
            providers = listOf(p1, p2),
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val result = repo.getLyrics(
            title = "Tie",
            artist = "Artist",
            durationMs = 150_000L,
            providerOrder = listOf("p2", "p1"),
            enabledProviderIds = setOf("p1", "p2"),
        ) as LyricsResult.Synced

        assertEquals("Two", result.sourceName)
    }

    @Test
    fun `propagates coroutine cancellation on track change`() = runTest {
        val dao = FakeDao()
        val slow = StubProvider("slow", "Slow", supportsWordTiming = true) {
            delay(10_000L)
            ProviderResult.Synced("[00:01.00]Late")
        }
        val repo = LyricsRepository(
            providers = listOf(slow),
            dao = dao,
            ioDispatcher = UnconfinedTestDispatcher(testScheduler),
        )

        val job = async {
            repo.getLyrics("Old Song", "Artist", durationMs = 180_000L)
        }
        job.cancel(CancellationException("Track changed"))
        assertTrue(job.isCancelled)
        assertTrue(dao.store.isEmpty())
    }

    @Test
    fun `lyricsplus provider merges syllables and falls back to second mirror on 429`() = runTest {
        val mirror1 = object : LyricsPlusApi {
            override suspend fun getLyrics(
                title: String,
                artist: String,
                album: String?,
                durationSec: Int?,
                isrc: String?,
                source: String,
            ): Response<LyricsPlusResponseDto> {
                return Response.error(429, "{}".toResponseBody("application/json".toMediaType()))
            }
        }
        val mirror2 = object : LyricsPlusApi {
            override suspend fun getLyrics(
                title: String,
                artist: String,
                album: String?,
                durationSec: Int?,
                isrc: String?,
                source: String,
            ): Response<LyricsPlusResponseDto> {
                return Response.success(
                    LyricsPlusResponseDto(
                        type = "Word",
                        metadata = LyricsPlusMetadataDto(
                            provider = "apple",
                            title = "Sunrise",
                            artist = "Demo Artist",
                            durationMs = 180_000L,
                        ),
                        lyrics = listOf(
                            LyricsPlusLineDto(
                                timeMs = 4_000L,
                                durationMs = 2_000L,
                                text = "Morning light",
                                syllabus = listOf(
                                    LyricsPlusSyllableDto(4_000L, 400L, "Morn"),
                                    LyricsPlusSyllableDto(4_400L, 400L, "ing "),
                                    LyricsPlusSyllableDto(4_900L, 800L, "light"),
                                ),
                            )
                        ),
                    )
                )
            }
        }

        val provider = LyricsPlusProvider(listOf(mirror1, mirror2))
        val res = provider.fetch(TrackQuery("Sunrise", "Demo Artist", durationSec = 180))

        assertTrue(res is ProviderResult.Synced)
        res as ProviderResult.Synced
        assertEquals(TimingQuality.WORD, res.timingQuality)
        assertEquals(2, res.parsedLines.single().words.size)
        assertEquals("Morning", res.parsedLines.single().words[0].text)
        assertEquals(4_000L, res.parsedLines.single().words[0].startMs)
        assertEquals(4_800L, res.parsedLines.single().words[0].endMs)
        assertEquals("light", res.parsedLines.single().words[1].text)
    }

    @Test
    fun `migration 3 to 4 preserves existing lyrics cache and song offsets`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbName = "migration_3_4_test.db"
        context.deleteDatabase(dbName)

        val callback = object : SupportSQLiteOpenHelper.Callback(3) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyrics_cache` (
                        `cacheKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `durationSec` INTEGER NOT NULL,
                        `syncedLyrics` TEXT,
                        `plainLyrics` TEXT,
                        `instrumental` INTEGER NOT NULL,
                        `isNotFound` INTEGER NOT NULL,
                        `fetchedAtMs` INTEGER NOT NULL,
                        `providerName` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`cacheKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `song_offsets` (
                        `songKey` TEXT NOT NULL,
                        `offsetMs` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`songKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `lyrics_cache` VALUES (
                        'track|artist|200', 'Track', 'Artist', 200, '[00:01.00]Saved lyric', NULL, 0, 0, 123456, 'LRCLIB'
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO `song_offsets` VALUES ('track|artist|200', -350, 123456)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val db = helper.writableDatabase
        LyricsDatabase.MIGRATION_3_4.migrate(db)

        db.query("SELECT syncedLyrics, timingQuality, format FROM lyrics_cache WHERE cacheKey = 'track|artist|200'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("[00:01.00]Saved lyric", c.getString(0))
            assertEquals("LINE", c.getString(1))
            assertEquals("LRC", c.getString(2))
        }
        db.query("SELECT offsetMs FROM song_offsets WHERE songKey = 'track|artist|200'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(-350, c.getInt(0))
        }

        helper.close()
        context.deleteDatabase(dbName)
    }
}
