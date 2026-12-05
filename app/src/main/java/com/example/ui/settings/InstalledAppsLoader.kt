package com.example.ui.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(
    val packageName: String,
    val label: String,
    val isLikelyMusicApp: Boolean,
    val wasDetected: Boolean,
)

object InstalledAppsLoader {

    private val knownMusicPackages = setOf(
        "com.spotify.music",
        "com.spotify.lite",
        "com.google.android.apps.youtube.music",
        "com.google.android.youtube",
        "com.apple.android.music",
        "com.amazon.mp3",
        "com.aspiro.tidal",
        "com.soundcloud.android",
        "deezer.android.app",
        "com.pandora.android",
        "org.videolan.vlc",
        "com.maxmpz.audioplayer",
        "in.krosbits.musicolet",
        "com.piyush.music",
        "com.sec.android.app.music",
        "com.jio.media.jiobeats",
        "com.gaana",
        "com.bsbportal.music",
        "com.bandcamp.android",
        "au.com.shiftyjelly.pocketcasts",
        "com.audible.application",
        "com.miui.player",
        "com.oppo.music",
        "com.heytap.music",
        "com.vivo.music",
        "com.plexapp.android",
        "app.revanced.android.apps.youtube.music",
        "app.revanced.android.youtube",
        "com.aimp.player",
        "com.foobar2000.foobar2000",
        "com.neutroncode.mp",
        "code.name.monkey.retromusic",
        "com.salt.music",
    )

    private val musicKeywords = listOf(
        "music", "audio", "player", "spotify", "podcast", "radio", "sound", "mp3", "tune", "fm", "tidal", "deezer",
    )

    suspend fun loadApps(
        context: Context,
        detectedPackages: Set<String>,
        allowedPackages: Set<String>,
    ): List<AppEntry> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)

        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val appMap = linkedMapOf<String, AppEntry>()

        for (info in resolveInfos) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || pkg in appMap) continue
            val label = info.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            val likelyMusic = isLikelyMusic(pkg, label)
            appMap[pkg] = AppEntry(
                packageName = pkg,
                label = label,
                isLikelyMusicApp = likelyMusic,
                wasDetected = pkg in detectedPackages,
            )
        }

        // Ensure any previously detected or currently allowed packages appear even if non-launcher
        for (pkg in (detectedPackages + allowedPackages)) {
            if (pkg.isBlank() || pkg == selfPkg || pkg in appMap) continue
            val label = runCatching {
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(pkg)

            appMap[pkg] = AppEntry(
                packageName = pkg,
                label = label,
                isLikelyMusicApp = true,
                wasDetected = pkg in detectedPackages,
            )
        }

        appMap.values.sortedWith(
            compareByDescending<AppEntry> { it.packageName in allowedPackages }
                .thenByDescending { it.wasDetected }
                .thenByDescending { it.isLikelyMusicApp }
                .thenBy { it.label.lowercase() }
        )
    }

    private fun isLikelyMusic(packageName: String, label: String): Boolean {
        if (packageName in knownMusicPackages) return true
        val combined = "$packageName $label".lowercase()
        return musicKeywords.any { it in combined }
    }
}
