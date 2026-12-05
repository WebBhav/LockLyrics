package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.settings.ThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnElectricCyan,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = OnElectricCyanContainer,
    secondary = WarmCoral,
    onSecondary = OnWarmCoral,
    secondaryContainer = WarmCoralContainer,
    onSecondaryContainer = OnWarmCoralContainer,
    tertiary = StudioViolet,
    onTertiary = OnStudioViolet,
    tertiaryContainer = StudioVioletContainer,
    onTertiaryContainer = OnStudioVioletContainer,
    background = ObsidianBackground,
    onBackground = InkLight,
    surface = ObsidianSurface,
    onSurface = InkLight,
    surfaceVariant = ObsidianSurfaceContainerHigh,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceContainer,
    surfaceContainerHigh = ObsidianSurfaceContainerHigh,
    surfaceContainerHighest = Color(0xFF243046),
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineVariant,
)

private val LightColorScheme = lightColorScheme(
    primary = DeepCyanLight,
    onPrimary = OnDeepCyanLight,
    primaryContainer = DeepCyanContainerLight,
    onPrimaryContainer = OnDeepCyanContainerLight,
    secondary = DeepCoralLight,
    onSecondary = OnDeepCoralLight,
    secondaryContainer = DeepCoralContainerLight,
    onSecondaryContainer = OnDeepCoralContainerLight,
    tertiary = DeepVioletLight,
    onTertiary = OnDeepVioletLight,
    tertiaryContainer = DeepVioletContainerLight,
    onTertiaryContainer = OnDeepVioletContainerLight,
    background = StudioBackgroundLight,
    onBackground = InkDark,
    surface = StudioSurfaceLight,
    onSurface = InkDark,
    surfaceVariant = StudioSurfaceContainerHighLight,
    onSurfaceVariant = InkMutedDark,
    surfaceContainerLowest = StudioSurfaceLight,
    surfaceContainerLow = StudioBackgroundLight,
    surfaceContainer = StudioSurfaceContainerLight,
    surfaceContainerHigh = StudioSurfaceContainerHighLight,
    surfaceContainerHighest = Color(0xFFD8E2F2),
    outline = StudioOutlineLight,
    outlineVariant = StudioOutlineVariantLight,
)

val LockLyricsShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Immutable
data class LockLyricsExtendedColors(
    val statusGranted: Color,
    val statusPending: Color,
)

val LocalExtendedColors = staticCompositionLocalOf {
    LockLyricsExtendedColors(
        statusGranted = StatusGrantedDark,
        statusPending = StatusPendingDark,
    )
}

@Composable
fun LockLyricsTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val extendedColors = if (darkTheme) {
        LockLyricsExtendedColors(
            statusGranted = StatusGrantedDark,
            statusPending = StatusPendingDark,
        )
    } else {
        LockLyricsExtendedColors(
            statusGranted = StatusGrantedLight,
            statusPending = StatusPendingLight,
        )
    }

    CompositionLocalProvider(LocalExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LockLyricsTypography,
            shapes = LockLyricsShapes,
            content = content,
        )
    }
}
