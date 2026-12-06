package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Shapes
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.settings.ThemeMode

private val SpotifyDarkColorScheme = darkColorScheme(
    primary = SpotifyGreen,
    onPrimary = SpotifyOnGreen,
    primaryContainer = SpotifyGreen,
    onPrimaryContainer = SpotifyOnGreen,
    secondary = SpotifyGreenHighlight,
    onSecondary = SpotifyOnGreen,
    secondaryContainer = SpotifyDarkElevated,
    onSecondaryContainer = SpotifyDarkTextPrimary,
    tertiary = SpotifyWarning,
    onTertiary = SpotifyOnGreen,
    tertiaryContainer = SpotifyDarkElevated,
    onTertiaryContainer = SpotifyWarning,
    background = SpotifyDarkBackground,
    onBackground = SpotifyDarkTextPrimary,
    surface = SpotifyDarkSurface,
    onSurface = SpotifyDarkTextPrimary,
    surfaceVariant = SpotifyDarkElevated,
    onSurfaceVariant = SpotifyDarkTextSecondary,
    surfaceContainerLowest = SpotifyDarkBackground,
    surfaceContainerLow = SpotifyDarkBackground,
    surfaceContainer = SpotifyDarkSurface,
    surfaceContainerHigh = SpotifyDarkElevated,
    surfaceContainerHighest = SpotifyDarkDivider,
    outline = SpotifyDisabledTrack,
    outlineVariant = SpotifyDarkDivider,
    error = SpotifyError,
    onError = SpotifyDarkTextPrimary,
    errorContainer = Color(0xFF3A1217),
    onErrorContainer = Color(0xFFFFDAD9),
)

private val SpotifyLightColorScheme = lightColorScheme(
    primary = SpotifyGreen,
    onPrimary = SpotifyOnGreen,
    primaryContainer = SpotifyGreen,
    onPrimaryContainer = SpotifyOnGreen,
    secondary = SpotifyLightGreenText,
    onSecondary = SpotifyLightBackground,
    secondaryContainer = SpotifyLightElevated,
    onSecondaryContainer = SpotifyLightTextPrimary,
    tertiary = SpotifyLightWarning,
    onTertiary = SpotifyLightBackground,
    tertiaryContainer = SpotifyLightElevated,
    onTertiaryContainer = SpotifyLightWarning,
    background = SpotifyLightBackground,
    onBackground = SpotifyLightTextPrimary,
    surface = SpotifyLightSurface,
    onSurface = SpotifyLightTextPrimary,
    surfaceVariant = SpotifyLightElevated,
    onSurfaceVariant = SpotifyLightTextSecondary,
    surfaceContainerLowest = SpotifyLightBackground,
    surfaceContainerLow = SpotifyLightBackground,
    surfaceContainer = SpotifyLightSurface,
    surfaceContainerHigh = SpotifyLightElevated,
    surfaceContainerHighest = SpotifyLightDivider,
    outline = Color(0xFFB3B3B3),
    outlineVariant = SpotifyLightDivider,
    error = SpotifyError,
    onError = SpotifyLightBackground,
    errorContainer = Color(0xFFFFE5E7),
    onErrorContainer = Color(0xFF6B0611),
)

val LockLyricsShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

@Immutable
data class LockLyricsExtendedColors(
    val isDark: Boolean,
    val statusGranted: Color,
    val statusPending: Color,
    val greenTextOrIcon: Color,
    val accentHighlight: Color,
    val elevatedSurface: Color,
    val divider: Color,
    val chipUnselected: Color,
    val secondaryOutline: Color,
    val switchOffTrack: Color,
    val error: Color,
)

val LocalExtendedColors = staticCompositionLocalOf {
    LockLyricsExtendedColors(
        isDark = true,
        statusGranted = SpotifyGreen,
        statusPending = SpotifyWarning,
        greenTextOrIcon = SpotifyGreen,
        accentHighlight = SpotifyGreenHighlight,
        elevatedSurface = SpotifyDarkElevated,
        divider = SpotifyDarkDivider,
        chipUnselected = SpotifyDarkDivider,
        secondaryOutline = Color.White.copy(alpha = 0.72f),
        switchOffTrack = SpotifyDisabledTrack,
        error = SpotifyError,
    )
}

@Composable
fun isDarkThemeFor(themeMode: ThemeMode): Boolean {
    return when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
}

@Composable
fun LockLyricsTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    // Dynamic/Material You color is permanently disabled so the Spotify palette stays consistent.
    val darkTheme = isDarkThemeFor(themeMode)
    val colorScheme = if (darkTheme) SpotifyDarkColorScheme else SpotifyLightColorScheme

    val extendedColors = if (darkTheme) {
        LockLyricsExtendedColors(
            isDark = true,
            statusGranted = SpotifyGreen,
            statusPending = SpotifyWarning,
            greenTextOrIcon = SpotifyGreen,
            accentHighlight = SpotifyGreenHighlight,
            elevatedSurface = SpotifyDarkElevated,
            divider = SpotifyDarkDivider,
            chipUnselected = SpotifyDarkDivider,
            secondaryOutline = Color.White.copy(alpha = 0.72f),
            switchOffTrack = SpotifyDisabledTrack,
            error = SpotifyError,
        )
    } else {
        LockLyricsExtendedColors(
            isDark = false,
            statusGranted = SpotifyLightGreenText,
            statusPending = SpotifyWarning,
            greenTextOrIcon = SpotifyLightGreenText,
            accentHighlight = SpotifyGreen,
            elevatedSurface = SpotifyLightElevated,
            divider = SpotifyLightDivider,
            chipUnselected = SpotifyLightElevated,
            secondaryOutline = SpotifyLightTextPrimary.copy(alpha = 0.45f),
            switchOffTrack = SpotifyDisabledTrack,
            error = SpotifyError,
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

@Composable
fun spotifyCardColors() = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
)

@Composable
fun spotifyCardElevation() = CardDefaults.cardElevation(
    defaultElevation = 0.dp,
    pressedElevation = 0.dp,
    focusedElevation = 0.dp,
    hoveredElevation = 0.dp,
    draggedElevation = 0.dp,
    disabledElevation = 0.dp,
)

@Composable
fun spotifySwitchColors(): SwitchColors {
    val ext = LocalExtendedColors.current
    return SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = SpotifyGreen,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = Color.White,
        uncheckedTrackColor = ext.switchOffTrack,
        uncheckedBorderColor = Color.Transparent,
        disabledCheckedThumbColor = Color.White.copy(alpha = 0.6f),
        disabledCheckedTrackColor = SpotifyGreen.copy(alpha = 0.4f),
        disabledUncheckedThumbColor = Color.White.copy(alpha = 0.6f),
        disabledUncheckedTrackColor = ext.switchOffTrack.copy(alpha = 0.4f),
    )
}

@Composable
fun spotifySliderColors(): SliderColors {
    val ext = LocalExtendedColors.current
    return SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = SpotifyGreen,
        inactiveTrackColor = ext.switchOffTrack,
        activeTickColor = Color.Transparent,
        inactiveTickColor = Color.Transparent,
        disabledThumbColor = Color.White.copy(alpha = 0.45f),
        disabledActiveTrackColor = SpotifyGreen.copy(alpha = 0.35f),
        disabledInactiveTrackColor = ext.switchOffTrack.copy(alpha = 0.35f),
    )
}

@Composable
fun spotifyCheckboxColors(): CheckboxColors {
    val ext = LocalExtendedColors.current
    return CheckboxDefaults.colors(
        checkedColor = SpotifyGreen,
        checkmarkColor = SpotifyOnGreen,
        uncheckedColor = ext.switchOffTrack,
    )
}

@Composable
fun spotifyFilterChipColors(): SelectableChipColors {
    val ext = LocalExtendedColors.current
    return FilterChipDefaults.filterChipColors(
        containerColor = ext.chipUnselected,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurface,
        selectedContainerColor = SpotifyGreen,
        selectedLabelColor = SpotifyOnGreen,
        selectedLeadingIconColor = SpotifyOnGreen,
    )
}

@Composable
fun SpotifyPrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = SpotifyGreen,
            contentColor = SpotifyOnGreen,
            disabledContainerColor = SpotifyDisabledTrack.copy(alpha = 0.45f),
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
        ),
        contentPadding = contentPadding,
        modifier = modifier.heightIn(min = 48.dp),
        content = content,
    )
}

@Composable
fun SpotifySecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val ext = LocalExtendedColors.current
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        border = BorderStroke(
            width = 1.dp,
            color = if (enabled) ext.secondaryOutline else ext.switchOffTrack.copy(alpha = 0.5f),
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        ),
        contentPadding = contentPadding,
        modifier = modifier.heightIn(min = 48.dp),
        content = content,
    )
}

/**
 * Pill-shaped segmented option row matching Spotify's filter-chip aesthetic:
 * selected = `#1DB954` fill + `#000000` bold text;
 * unselected = `#2A2A2A` (dark) / `#EBEBEB` (light) + primary text.
 */
@Composable
fun <T> SpotifyPillSelector(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    optionTestTag: ((T) -> String)? = null,
) {
    val ext = LocalExtendedColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = CircleShape,
                color = if (isSelected) SpotifyGreen else ext.chipUnselected,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .then(
                        if (optionTestTag != null) {
                            Modifier.testTag(optionTestTag(value))
                        } else {
                            Modifier
                        }
                    ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = if (isSelected) SpotifyOnGreen else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
