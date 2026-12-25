package com.example.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.service.NowPlayingListenerService

data class PermissionSnapshot(
    val notificationAccessGranted: Boolean = false,
    val postNotificationsGranted: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val fullScreenIntentAllowed: Boolean = true,
    val overlayGranted: Boolean = false,
    val batteryOptimizationExempt: Boolean = false,
) {
    val allGranted: Boolean
        get() = notificationAccessGranted &&
            postNotificationsGranted &&
            notificationsEnabled &&
            overlayGranted &&
            batteryOptimizationExempt
}

object PermissionHelper {

    fun checkAll(context: Context): PermissionSnapshot {
        return PermissionSnapshot(
            notificationAccessGranted = isNotificationAccessGranted(context),
            postNotificationsGranted = isPostNotificationsGranted(context),
            notificationsEnabled = areNotificationsEnabled(context),
            fullScreenIntentAllowed = isFullScreenIntentAllowed(context),
            overlayGranted = canDrawOverlays(context),
            batteryOptimizationExempt = isBatteryOptimizationExempt(context),
        )
    }

    fun isNotificationAccessGranted(context: Context): Boolean {
        return runCatching {
            val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
            context.packageName in enabledPackages
        }.getOrDefault(false)
    }

    fun isPostNotificationsGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            }.getOrDefault(false)
        } else {
            true
        }
    }

    fun areNotificationsEnabled(context: Context): Boolean {
        return try {
            isPostNotificationsGranted(context) &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            false
        }
    }

    fun isFullScreenIntentAllowed(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
            }.getOrDefault(false)
        } else {
            true
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return runCatching {
            Settings.canDrawOverlays(context)
        }.getOrDefault(false)
    }

    fun isBatteryOptimizationExempt(context: Context): Boolean {
        return runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
    }

    fun requestListenerRebindIfGranted(context: Context) {
        if (isNotificationAccessGranted(context)) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(context, NowPlayingListenerService::class.java)
                )
            }
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivitySafely(context, intent)
    }

    fun openOverlaySettings(context: Context) {
        val directIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:${context.packageName}".toUri(),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!startActivitySafely(context, directIntent)) {
            val fallback = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(context, fallback)
        }
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                "package:${context.packageName}".toUri(),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (startActivitySafely(context, intent)) return
        }
        openAppNotificationSettings(context)
    }

    @SuppressLint("BatteryLife")
    fun openBatteryOptimizationSettings(context: Context) {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            "package:${context.packageName}".toUri(),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (!startActivitySafely(context, directIntent)) {
            val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivitySafely(context, fallbackIntent)
        }
    }

    private fun startActivitySafely(context: Context, intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
