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

data class AppSettings(
    /**
     * Set of allowed music player package names.
     * An empty set means ALL music apps are allowed (default behavior).
     */
    val allowedPackages: Set<String> = emptySet(),
    val offsetMs: Int = 0,
    val fontSizeSp: Float = 28f,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val lockScreenActivityEnabled: Boolean = true,
    val ongoingNotificationEnabled: Boolean = true,
) {
    fun isPackageAllowed(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return allowedPackages.isEmpty() || packageName in allowedPackages
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val ALLOWED_PACKAGES = stringSetPreferencesKey("allowed_packages")
        val OFFSET_MS = intPreferencesKey("offset_ms")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LOCK_SCREEN_ACTIVITY_ENABLED = booleanPreferencesKey("lock_screen_activity_enabled")
        val ONGOING_NOTIFICATION_ENABLED = booleanPreferencesKey("ongoing_notification_enabled")
    }

    val settings: Flow<AppSettings> = context.lockLyricsDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
            val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.SYSTEM)
            AppSettings(
                allowedPackages = prefs[Keys.ALLOWED_PACKAGES] ?: emptySet(),
                offsetMs = (prefs[Keys.OFFSET_MS] ?: 0).coerceIn(-2000, 2000),
                fontSizeSp = (prefs[Keys.FONT_SIZE_SP] ?: 28f).coerceIn(18f, 44f),
                themeMode = themeMode,
                lockScreenActivityEnabled = prefs[Keys.LOCK_SCREEN_ACTIVITY_ENABLED] ?: true,
                ongoingNotificationEnabled = prefs[Keys.ONGOING_NOTIFICATION_ENABLED] ?: true,
            )
        }

    suspend fun setAllowedPackages(packages: Set<String>) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.ALLOWED_PACKAGES] = packages
        }
    }

    suspend fun setOffsetMs(offsetMs: Int) {
        context.lockLyricsDataStore.edit { prefs ->
            prefs[Keys.OFFSET_MS] = offsetMs.coerceIn(-2000, 2000)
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
}
