package com.example.ui.lyrics

import android.animation.ValueAnimator
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.lyrics.LyricsResult
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.PlusJakartaFontFamily
import com.example.ui.theme.SpotifyDarkElevated
import com.example.ui.theme.SpotifyDarkSurface
import com.example.ui.theme.SpotifyDarkTextPrimary
import com.example.ui.theme.SpotifyDarkTextSecondary
import com.example.ui.theme.SpotifyGreen
import java.util.Locale
import kotlinx.coroutines.isActive

private const val VINYL_DEGREES_PER_SECOND = 30f // 12 s per revolution

/**
 * Reusable vinyl-record Music Card displaying album artwork inside a continuously rotating disc
 * that pauses smoothly preserving angle continuity, respects reduced-motion settings, downscales
 * artwork safely, and shows elapsed/remaining time plus optional lyrics status and Retry action.
 */
@Composable
fun MusicCard(
    title: String,
    artist: String,
    albumArt: Bitmap?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    lyricsResult: LyricsResult,
    onRetryLyrics: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val downscaledArt = remember(albumArt) {
        ArtworkUtils.downscaleSafely(albumArt, maxEdgePx = 512)?.asImageBitmap()
    }

    val animationsEnabled = remember {
        runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
    }

    // Angle continuity across play/pause transitions
    var rotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, animationsEnabled) {
        if (!isPlaying || !animationsEnabled) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSec = ((frameNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    rotationDeg = (rotationDeg + deltaSec * VINYL_DEGREES_PER_SECOND) % 360f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val clampedPos = if (safeDuration > 0L) positionMs.coerceIn(0L, safeDuration) else positionMs.coerceAtLeast(0L)
    val remainingMs = if (safeDuration > 0L) (safeDuration - clampedPos).coerceAtLeast(0L) else 0L
    val progress = if (safeDuration > 0L) (clampedPos.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f) else 0f

    val statusText = when (lyricsResult) {
        is LyricsResult.Loading -> stringResource(R.string.music_card_loading)
        is LyricsResult.NotFound -> if (lyricsResult.instrumental) {
            stringResource(R.string.music_card_instrumental)
        } else {
            stringResource(R.string.music_card_not_found)
        }
        is LyricsResult.Error -> stringResource(R.string.music_card_error)
        else -> null
    }
    val showRetryButton = onRetryLyrics != null &&
        (lyricsResult is LyricsResult.NotFound || lyricsResult is LyricsResult.Error)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .testTag("music_card_container"),
        contentAlignment = Alignment.Center,
    ) {
        val compactHeight = maxHeight < 340.dp
        val discMaxSize = if (compactHeight) 148.dp else 224.dp

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = SpotifyDarkSurface.copy(alpha = 0.80f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("music_card"),
        ) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 22.dp,
                    vertical = if (compactHeight) 16.dp else 24.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compactHeight) 10.dp else 16.dp),
            ) {
                // Vinyl record with circular album-art center label
                Box(
                    modifier = Modifier
                        .size(discMaxSize)
                        .aspectRatio(1f)
                        .graphicsLayer {
                            rotationZ = rotationDeg
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    // Disc body & grooves drawn cleanly with minimal overdraw
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val radius = size.minDimension / 2f
                        val center = this.center
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Color(0xFF242424),
                                    Color(0xFF0E0E0E),
                                    Color(0xFF1A1A1A),
                                    Color(0xFF0A0A0A),
                                ),
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                        )
                        // Subtle concentric vinyl grooves
                        val grooveStroke = Stroke(width = 1.dp.toPx())
                        for (fraction in listOf(0.92f, 0.84f, 0.76f, 0.68f)) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.06f),
                                radius = radius * fraction,
                                style = grooveStroke,
                            )
                        }
                    }

                    // Circular album art label
                    Box(
                        modifier = Modifier
                            .fillMaxSize(0.56f)
                            .clip(CircleShape)
                            .background(Color(0xFF121212)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (downscaledArt != null) {
                            Image(
                                bitmap = downscaledArt,
                                contentDescription = stringResource(R.string.cd_music_card_album_art),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                contentDescription = stringResource(R.string.cd_music_card_album_art),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(0.76f),
                            )
                        }

                        // Tiny spindle hole
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF121212)),
                        )
                    }
                }

                // Title & artist
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title.ifBlank { stringResource(R.string.app_name) },
                        fontFamily = OutfitFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (compactHeight) 18.sp else 21.sp,
                        color = SpotifyDarkTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("music_card_title"),
                    )
                    Text(
                        text = artist.ifBlank { stringResource(R.string.unknown_artist) },
                        fontFamily = PlusJakartaFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        color = SpotifyDarkTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("music_card_artist"),
                    )
                }

                // Thin progress bar + elapsed / remaining time
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = SpotifyGreen,
                        trackColor = Color(0xFF535353),
                        strokeCap = StrokeCap.Round,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val tabularStyle = TextStyle(
                            fontFamily = PlusJakartaFontFamily,
                            fontSize = 12.sp,
                            color = SpotifyDarkTextSecondary,
                            fontFeatureSettings = "tnum",
                        )
                        Text(
                            text = formatMusicCardTime(clampedPos),
                            style = tabularStyle,
                        )
                        Text(
                            text = if (safeDuration > 0L) "-${formatMusicCardTime(remainingMs)}" else "--:--",
                            style = tabularStyle,
                        )
                    }
                }

                if (statusText != null) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = SpotifyDarkTextSecondary,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (showRetryButton && onRetryLyrics != null) {
                    Surface(
                        onClick = onRetryLyrics,
                        shape = CircleShape,
                        color = SpotifyDarkElevated,
                        border = BorderStroke(1.dp, SpotifyDarkTextPrimary.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("music_card_retry_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = SpotifyDarkTextPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_retry_lyrics),
                                style = MaterialTheme.typography.labelLarge,
                                color = SpotifyDarkTextPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatMusicCardTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1_000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", min, sec)
}
