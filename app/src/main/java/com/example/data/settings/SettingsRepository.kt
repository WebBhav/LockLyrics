package com.example.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.lyrics.LyricsCatalog
import com.example.data.lyrics.SongOffsetRepository
import com.example.domain.lyrics.PunctuationMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.lockLyricsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lock_lyrics_settings"
)

enum class ThemeMode {
    SYSTEM,
    DARK,
    LIGHT,
}

enum class LyricsStyle {
    WORD_BY_WORD,
    FULL_LINES,
}

enum class LyricsPage {
    LYRICS,
    CONSTELLATION,
    MUSIC_CARD,
}

data class AppSettings(
    /**
     * Set of allowed music player package names.
     * An empty set means ALL music apps are allowed (default behavior).
     */
    val allowedPackages: Set<String> = emptySet(),
    /**
     * Legacy global offset preserved as the default fallback for songs that have not yet saved
     * a per-song offset in Room (`song_offsets`).
     */
    val legacyGlobalOffsetMs: Int = 0,
    val fontSizeSp: Float = 28f,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val lyricsStyle: LyricsStyle = LyricsStyle.WORD_BY_WORD,
    val punctuationMode: PunctuationMode = PunctuationMode.MINIMAL,
    val edgeGlowEnabled: Boolean = true,
    val cornerRadiusDp: Float = DEFAULT_CORNER_RADIUS_DP,
    val lockScreenActivityEnabled: Boolean = true,
    val ongoingNotificationEnabled: Boolean = true,
    val fallbackLyricsEnabled: Boolean = true,
    val enabledProviders: Set<String> = LyricsCatalog.defaultEnabledIds,
    val providerOrder: List<String> = LyricsCatalog.defaultOrderIds,
    val defaultLyricsPage: LyricsPage = LyricsPage.LYRICS,
    val wordsOnScreen: Int = DEFAULT_WORDS_ON_SCREEN,
    val depthDustEnabled: Boolean = true,
    val tiltParallaxEnabled: Boolean = true,
    val breakMinSeconds: Int = DEFAULT_BREAK_MIN_SECONDS,
    val breakDiagnosticsEnabled: Boolean = false,
    val constellationPageEnabled: Boolean = true,
    val constellationTwinkleEnabled: Boolean = true,
) {
    fun isPackageAllowed(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return allowedPackages.isEmpty() || packageName in allowedPackages
    }

    /**
     * Edge glow is automatically disabled whenever Android Battery Saver is active.
     */
    fun isEdgeGlowActive(isBatterySaverOn: Boolean): Boolean {
        return edgeGlowEnabled && !isBatterySaverOn
    }

    /**
     * Depth dust is automatically disabled whenever Android Battery Saver is active.
     */
    fun isDepthDustActive(isBatterySaverOn: Boolean): Boolean {
        return depthDustEnabled && !isBatterySaverOn
    }

    val breakMinMs: Long
        get() = breakMinSeconds.coerceIn(MIN_BREAK_SECONDS, MAX_BREAK_SECONDS) * 1_000L

    companion object {
        const val DEFAULT_CORNER_RADIUS_DP = 40f
        const val MIN_CORNER_RADIUS_DP = 0f
        const val MAX_CORNER_RADIUS_DP = 64f
        const val DEFAULT_WORDS_ON_SCREEN = 4
        const val MIN_WORDS_ON_SCREEN = 2
        const val MAX_WORDS_ON_SCREEN = 5
        const val DEFAULT_BREAK_MIN_SECONDS = 10
        const val MIN_BREAK_SECONDS = 6
        const val MAX_BREAK_SECONDS = 30
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ALLOWED_PACKAGES = stringSetPreferencesKey("allowed_packages")
        val OFFSET_MS = intPreferencesKey("offset_ms")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LYRICS_STYLE = stringPreferencesKey("lyrics_style")
        val PUNCTUATION_MODE = stringPreferencesKey("punctuation_mode")
        val EDGE_GLOW_ENABLED = booleanPreferencesKey("edge_glow_enabled")
        val CORNER_RADIUS_DP = floatPreferencesKey("corner_radius_dp")
        val LOCK_SCREEN_ACTIVITY_ENABLED = booleanPreferencesKey("lock_screen_activity_enabled")
        val ONGOING_NOTIFICATION_ENABLED = booleanPreferencesKey("ongoing_notification_enabled")
        val FALLBACK_LYRICS_ENABLED = booleanPreferencesKey("fallback_lyrics_enabled")
        val ENABLED_PROVIDERS = stringSetPreferencesKey("enabled_providers")
        val PROVIDER_ORDER = stringPreferencesKey("provider_order")
        val DEFAULT_LYRICS_PAGE = stringPreferencesKey("default_lyrics_page")
        val WORDS_ON_SCREEN = intPreferencesKey("words_on_screen")
        val DEPTH_DUST_ENABLED = booleanPreferencesKey("depth_dust_enabled")
        val TILT_PARALLAX_ENABLED = booleanPreferencesKey("tilt_parallax_enabled")
        val BREAK_MIN_SECONDS = intPreferencesKey("break_min_seconds")
        val BREAK_DIAGNOSTICS_ENABLED = booleanPreferencesKey("break_diagnostics_enabled")
        val CONSTELLATION_PAGE_ENABLED = booleanPreferencesKey("constellation_page_enabled")
        val CONSTELLATION_TWINKLE_ENABLED = booleanPreferencesKey("constellation_twinkle_enabled")
    }

    val settings: Flow<AppSettings> by lazy {
        context.lockLyricsDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { prefs ->
                val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
                val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.DARK)
                val styleName = prefs[Keys.LYRICS_STYLE] ?: LyricsStyle.WORD_BY_WORD.name
                val lyricsStyle = runCatching { LyricsStyle.valueOf(styleName) }
                    .getOrDefault(LyricsStyle.WORD_BY_WORD)
                val punctuationName = prefs[Keys.PUNCTUATION_MODE] ?: PunctuationMode.MINIMAL.name
                val punctuationMode = runCatching { PunctuationMode.valueOf(punctuationName) }
                    .getOrDefault(PunctuationMode.MINIMAL)
                AppSettings(
                    allowedPackages = prefs[Keys.ALLOWED_PACKAGES] ?: emptySet(),
                    legacyGlobalOffsetMs = (prefs[Keys.OFFSET_MS] ?: 0)
                        .coerceIn(SongOffsetRepository.MIN_OFFSET_MS, SongOffsetRepository.MAX_OFFSET_MS),
                    fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 28f).coerceIn(18f, 44f),
                    themeMode = themeMode,
                    lyricsStyle = lyricsStyle,
                    punctuationMode = punctuationMode,
                    edgeGlowEnabled = prefs[Keys.EDGE_GLOW_ENABLED] ?: true,
                    cornerRadiusDp = (prefs[Keys.CORNER_RADIUS_DP] ?: AppSettings.DEFAULT_CORNER_RADIUS_DP)
                        .coerceIn(AppSettings.MIN_CORNER_RADIUS_DP, AppSettings.MAX_CORNER_RADIUS_DP),
                    lockScreenActivityEnabled = prefs[Keys.LOCK_SCREEN_ACTIVITY_ENABLED] ?: true,
                    ongoingNotificationEnabled = prefs[Keys.ONGOING_NOTIFICATION_ENABLED] ?: true,
                    fallbackLyricsEnabled = prefs[Keys.FALLBACK_LYRICS_ENABLED] ?: true,
                    enabledProviders = prefs[Keys.ENABLED_PROVIDERS] ?: LyricsCatalog.defaultEnabledIds,
                    providerOrder = LyricsCatalog.normalizeOrder(
                        prefs[Keys.PROVIDER_ORDER]
                            ?.split(',')
                            ?.map { it.trim() }
                            ?.filter { it.isNotEmpty() }
                            .orEmpty()
                    ),
                    defaultLyricsPage = runCatching {
                        LyricsPage.valueOf(prefs[Keys.DEFAULT_LYRICS_PAGE] ?: LyricsPage.LYRICS.name)
                    }.getOrDefault(LyricsPage.LYRICS),
                    wordsOnScreen = (prefs[Keys.WORDS_ON_SCREEN]
                        ?: AppSettings.DEFAULT_WORDS_ON_SCREEN)
                        .coerceIn(
                            AppSettings.MIN_WORDS_ON_SCREEN,
                            AppSettings.MAX_WORDS_ON_SCREEN,
                        ),
                    depthDustEnabled = prefs[Keys.DEPTH_DUST_ENABLED] ?: true,
                    tiltParallaxEnabled = prefs[Keys.TILT_PARALLAX_ENABLED] ?: true,
                    breakMinSeconds = (prefs[Keys.BREAK_MIN_SECONDS]
                        ?: AppSettings.DEFAULT_BREAK_MIN_SECONDS)
                        .coerceIn(
                            AppSettings.MIN_BREAK_SECONDS,
                            AppSettings.MAX_BREAK_SECONDS,
                        ),
                    breakDiagnosticsEnabled = prefs[Keys.BREAK_DIAGNOSTICS_ENABLED] ?: false,
                    constellationPageEnabled = prefs[Keys.CONSTELLATION_PAGE_ENABLED] ?: true,
                    constellationTwinkleEnabled = prefs[Keys.CONSTELLATION_TWINKLE_ENABLED] ?: true,
                )
            }
    }

    suspend fun setAllowedPackages(packages: Set<String>) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.ALLOWED_PACKAGES] = packages
        }
    }

    suspend fun setFontSizeSp(fontSizeSp: Float) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.FONT_SIZE_SP] = fontSizeSp.coerceIn(18f, 44f)
        }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
        }
    }

    suspend fun setLyricsStyle(lyricsStyle: LyricsStyle) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.LYRICS_STYLE] = lyricsStyle.name
        }
    }

    suspend fun setPunctuationMode(mode: PunctuationMode) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.PUNCTUATION_MODE] = mode.name
        }
    }

    suspend fun setEdgeGlowEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.EDGE_GLOW_ENABLED] = enabled
        }
    }

    suspend fun setCornerRadiusDp(radiusDp: Float) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.CORNER_RADIUS_DP] = radiusDp.coerceIn(
                AppSettings.MIN_CORNER_RADIUS_DP,
                AppSettings.MAX_CORNER_RADIUS_DP,
            )
        }
    }

    suspend fun setLockScreenActivityEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.LOCK_SCREEN_ACTIVITY_ENABLED] = enabled
        }
    }

    suspend fun setOngoingNotificationEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.ONGOING_NOTIFICATION_ENABLED] = enabled
        }
    }

    suspend fun setFallbackLyricsEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.FALLBACK_LYRICS_ENABLED] = enabled
        }
    }

    suspend fun setWordsOnScreen(count: Int) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.WORDS_ON_SCREEN] = count.coerceIn(
                AppSettings.MIN_WORDS_ON_SCREEN,
                AppSettings.MAX_WORDS_ON_SCREEN,
            )
        }
    }

    suspend fun setDepthDustEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.DEPTH_DUST_ENABLED] = enabled
        }
    }

    suspend fun setTiltParallaxEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.TILT_PARALLAX_ENABLED] = enabled
        }
    }

    suspend fun setEnabledProviders(enabledIds: Set<String>) {
        val validIds = LyricsCatalog.availableDescriptors.map { it.id }.toSet()
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.ENABLED_PROVIDERS] = enabledIds.intersect(validIds)
        }
    }

    suspend fun setProviderOrder(orderIds: List<String>) {
        val normalized = LyricsCatalog.normalizeOrder(orderIds)
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.PROVIDER_ORDER] = normalized.joinToString(",")
        }
    }

    suspend fun setDefaultLyricsPage(page: LyricsPage) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.DEFAULT_LYRICS_PAGE] = page.name
        }
    }

    suspend fun setBreakMinSeconds(seconds: Int) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.BREAK_MIN_SECONDS] = seconds.coerceIn(
                AppSettings.MIN_BREAK_SECONDS,
                AppSettings.MAX_BREAK_SECONDS,
            )
        }
    }

    suspend fun setBreakDiagnosticsEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.BREAK_DIAGNOSTICS_ENABLED] = enabled
        }
    }

    suspend fun setConstellationPageEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.CONSTELLATION_PAGE_ENABLED] = enabled
        }
    }

    suspend fun setConstellationTwinkleEnabled(enabled: Boolean) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.CONSTELLATION_TWINKLE_ENABLED] = enabled
        }
    }
}
