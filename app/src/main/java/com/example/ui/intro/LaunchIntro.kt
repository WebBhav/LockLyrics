package com.example.ui.intro

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.service.LyricsNotificationHelper
import com.example.ui.theme.OutfitFontFamily
import com.example.ui.theme.SpotifyDarkBackground
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.SpotifyGreenHighlight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Process-scoped cold-start gate ensuring [LaunchIntro] runs at most once per cold launch of
 * [com.example.MainActivity] and never on rotation, resume, notification taps, lock-screen
 * redirects, or when system animations are disabled.
 */
object LaunchIntroGate {
    const val MAIN_SCREEN_RISE_DP = 12f

    private val coldStartConsumed = AtomicBoolean(false)

    fun shouldShowOnMainActivityCreate(
        context: Context,
        intent: Intent?,
        savedInstanceState: Bundle?,
    ): Boolean {
        return try {
            if (savedInstanceState != null) {
                coldStartConsumed.set(true)
                return false
            }

            if (!coldStartConsumed.compareAndSet(false, true)) {
                return false
            }

            if (isLaunchedFromNotificationOrLockScreen(intent)) {
                return false
            }

            val action = intent?.action
            if (action != null && action != Intent.ACTION_MAIN) {
                return false
            }

            areSystemAnimationsEnabled(context)
        } catch (_: Throwable) {
            false
        }
    }

    private fun isLaunchedFromNotificationOrLockScreen(intent: Intent?): Boolean {
        if (intent == null) return false
        return intent.getBooleanExtra(LyricsNotificationHelper.EXTRA_OPEN_LYRICS, false) ||
            intent.getBooleanExtra(LyricsNotificationHelper.EXTRA_OPEN_SETTINGS, false)
    }

    private fun areSystemAnimationsEnabled(context: Context): Boolean {
        val scale = try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        } catch (_: Throwable) {
            1f
        }
        val animatorsEnabled = try {
            ValueAnimator.areAnimatorsEnabled()
        } catch (_: Throwable) {
            true
        }
        return scale > 0f && animatorsEnabled
    }
}

private val WordFlyInEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
fun LaunchIntro(
    onMainScreenOffsetChange: (Float) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnOffsetChange by rememberUpdatedState(onMainScreenOffsetChange)
    val currentOnFinished by rememberUpdatedState(onFinished)

    var hasDismissed by remember { mutableStateOf(false) }

    fun dismissImmediately() {
        if (hasDismissed) return
        hasDismissed = true
        try {
            currentOnOffsetChange(0f)
        } catch (_: Throwable) {
            // Fall back safely to normal screen
        }
        try {
            currentOnFinished()
        } catch (_: Throwable) {
            // Fall back safely to normal screen
        }
    }

    val shackleOffsetY = remember { Animatable(0f) }
    val sweepProgress = remember { Animatable(-0.35f) }
    val iconScale = remember { Animatable(1f) }
    val iconAlpha = remember { Animatable(1f) }
    val lockWordProgress = remember { Animatable(0f) }
    val lyricsWordProgress = remember { Animatable(0f) }
    val exitProgress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        try {
            currentOnOffsetChange(LaunchIntroGate.MAIN_SCREEN_RISE_DP)

            // 1. Shackle lifts slightly, then clicks back down with a small bounce (~310 ms)
            shackleOffsetY.animateTo(
                targetValue = -4.6f,
                animationSpec = tween(durationMillis = 130, easing = FastOutSlowInEasing),
            )
            shackleOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 180
                    -4.6f at 0
                    0.95f at 85 using FastOutLinearInEasing
                    -0.45f at 135 using FastOutSlowInEasing
                    0f at 180 using FastOutSlowInEasing
                },
            )

            // 2. Lighter green highlight (#1ED760) sweeps left to right across the green bar (~250 ms)
            sweepProgress.animateTo(
                targetValue = 1.35f,
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
            )

            // 3. Icon scales up slightly & fades out while "Lock" and "Lyrics" fly in (90 ms stagger)
            coroutineScope {
                launch {
                    iconScale.animateTo(
                        targetValue = 1.18f,
                        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                    )
                }
                launch {
                    iconAlpha.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    )
                }
                launch {
                    delay(20L)
                    lockWordProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 310, easing = WordFlyInEasing),
                    )
                }
                launch {
                    delay(110L) // 90 ms after "Lock"
                    lyricsWordProgress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 310, easing = WordFlyInEasing),
                    )
                }
            }

            delay(40L)

            // 4. Overlay fades out in 200 ms while the main screen rises 12 dp into place
            exitProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            ) {
                currentOnOffsetChange(LaunchIntroGate.MAIN_SCREEN_RISE_DP * (1f - value))
            }

            dismissImmediately()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            dismissImmediately()
        }
    }

    val skipLabel = stringResource(R.string.cd_launch_intro_skip)
    val lockWord = stringResource(R.string.intro_word_lock)
    val lyricsWord = stringResource(R.string.intro_word_lyrics)
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = (1f - exitProgress.value).coerceIn(0f, 1f)
            }
            .background(SpotifyDarkBackground)
            .semantics { contentDescription = skipLabel }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = skipLabel,
                role = Role.Button,
            ) {
                dismissImmediately()
            }
            .testTag("launch_intro_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        if (iconAlpha.value > 0.001f) {
            PadlockIntroIcon(
                shackleOffsetY = shackleOffsetY.value,
                sweepProgress = sweepProgress.value,
                modifier = Modifier
                    .size(156.dp)
                    .graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                        alpha = iconAlpha.value.coerceIn(0f, 1f)
                    },
            )
        }

        if (lockWordProgress.value > 0.001f || lyricsWordProgress.value > 0.001f) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlyInTitleWord(
                    text = lockWord,
                    progress = lockWordProgress.value,
                    startOffsetXDp = 14f,
                    startTiltZ = -2.5f,
                )
                FlyInTitleWord(
                    text = lyricsWord,
                    progress = lyricsWordProgress.value,
                    startOffsetXDp = -14f,
                    startTiltZ = 2.5f,
                )
            }
        }
    }
}

@Composable
private fun PadlockIntroIcon(
    shackleOffsetY: Float,
    sweepProgress: Float,
    modifier: Modifier = Modifier,
) {
    val shacklePath = remember {
        Path().apply {
            moveTo(22f, 25f)
            lineTo(22f, 21f)
            arcTo(
                rect = Rect(left = 22f, top = 11f, right = 42f, bottom = 31f),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false,
            )
            lineTo(42f, 25f)
        }
    }
    val greenBarPath = remember {
        Path().apply {
            addRoundRect(
                RoundRect(
                    left = 17.0f,
                    top = 30.0f,
                    right = 47.0f,
                    bottom = 34.2f,
                    cornerRadius = CornerRadius(2.1f, 2.1f),
                ),
            )
        }
    }

    Canvas(modifier = modifier) {
        try {
            val unit = min(size.width, size.height) / 108f
            if (unit <= 0f) return@Canvas

            withTransform({
                scale(scaleX = unit, scaleY = unit, pivot = Offset.Zero)
                translate(left = 22f, top = 24.2f)
                scale(scaleX = 1.2f, scaleY = 1.2f, pivot = Offset(32f, 29.8f))
            }) {
                // Shackle (lifts and clicks down with bounce)
                withTransform({
                    translate(left = 0f, top = shackleOffsetY)
                }) {
                    drawPath(
                        path = shacklePath,
                        color = Color.White,
                        style = Stroke(
                            width = 3.4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        ),
                    )
                }

                // Top green bar (#1DB954)
                drawRoundRect(
                    color = SpotifyGreen,
                    topLeft = Offset(17.0f, 30.0f),
                    size = Size(30.0f, 4.2f),
                    cornerRadius = CornerRadius(2.1f, 2.1f),
                )

                // Lighter green highlight (#1ED760) sweep left-to-right across the green bar
                if (sweepProgress > -0.3f && sweepProgress < 1.3f) {
                    val sweepCenterX = 17.0f + sweepProgress * 30.0f
                    val halfBand = 8.5f
                    clipPath(greenBarPath) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.Transparent,
                                    0.32f to SpotifyGreenHighlight,
                                    0.68f to SpotifyGreenHighlight,
                                    1.0f to Color.Transparent,
                                ),
                                startX = sweepCenterX - halfBand,
                                endX = sweepCenterX + halfBand,
                            ),
                            topLeft = Offset(17.0f, 30.0f),
                            size = Size(30.0f, 4.2f),
                        )
                    }
                }

                // Middle white bar (alpha 0.8)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.8f),
                    topLeft = Offset(21.0f, 39.0f),
                    size = Size(22.0f, 3.6f),
                    cornerRadius = CornerRadius(1.8f, 1.8f),
                )

                // Bottom white bar (alpha 0.42)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.42f),
                    topLeft = Offset(25.0f, 47.0f),
                    size = Size(14.0f, 3.2f),
                    cornerRadius = CornerRadius(1.6f, 1.6f),
                )
            }
        } catch (_: Throwable) {
            // Never crash on draw
        }
    }
}

@Composable
private fun FlyInTitleWord(
    text: String,
    progress: Float,
    startOffsetXDp: Float,
    startTiltZ: Float,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val remaining = 1f - clamped

    Text(
        text = text,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(
            fontFamily = OutfitFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 38.sp,
            letterSpacing = (-0.6).sp,
            color = Color.White,
            shadow = Shadow(
                color = Color.White.copy(alpha = 0.45f),
                offset = Offset.Zero,
                blurRadius = 26f,
            ),
        ),
        modifier = Modifier.graphicsLayer {
            val scale = 0.5f + 0.5f * clamped
            scaleX = scale
            scaleY = scale
            alpha = clamped
            translationX = (startOffsetXDp * remaining).dp.toPx()
            translationY = (-38f * remaining).dp.toPx()
            rotationX = 18f * remaining
            rotationZ = startTiltZ * remaining
            cameraDistance = 12f * density
        },
    )
}
