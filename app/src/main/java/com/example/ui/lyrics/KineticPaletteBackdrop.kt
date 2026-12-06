package com.example.ui.lyrics

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.example.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class AlbumPaletteColors(
    val primary: Color = Color(0xFF143A52),
    val secondary: Color = Color(0xFF3A1B3D),
    val glow: Color = Color(0xFF3FD6F5),
    val tintWhite: Color = Color(0xFFEAF9FF),
)

@Composable
fun rememberAlbumPaletteColors(albumArt: Bitmap?): AlbumPaletteColors {
    var extracted by remember { mutableStateOf(AlbumPaletteColors()) }

    LaunchedEffect(albumArt) {
        if (albumArt == null) {
            extracted = AlbumPaletteColors()
            return@LaunchedEffect
        }
        val paletteColors = withContext(Dispatchers.Default) {
            runCatching {
                val palette = Palette.from(albumArt).maximumColorCount(16).generate()
                val darkVibrant = palette.darkVibrantSwatch?.rgb
                val vibrant = palette.vibrantSwatch?.rgb
                val lightVibrant = palette.lightVibrantSwatch?.rgb
                val darkMuted = palette.darkMutedSwatch?.rgb
                val muted = palette.mutedSwatch?.rgb
                val dominant = palette.dominantSwatch?.rgb

                val primary = Color(darkVibrant ?: vibrant ?: dominant ?: 0xFF143A52.toInt())
                val secondary = Color(darkMuted ?: muted ?: darkVibrant ?: 0xFF3A1B3D.toInt())
                val glow = Color(vibrant ?: lightVibrant ?: muted ?: dominant ?: 0xFF3FD6F5.toInt())
                val tintWhite = lerp(Color.White, glow, 0.14f)

                AlbumPaletteColors(
                    primary = primary,
                    secondary = secondary,
                    glow = glow,
                    tintWhite = tintWhite,
                )
            }.getOrDefault(AlbumPaletteColors())
        }
        extracted = paletteColors
    }

    val primaryColor by animateColorAsState(
        targetValue = extracted.primary,
        animationSpec = tween(durationMillis = 1200),
        label = "palettePrimary",
    )
    val secondaryColor by animateColorAsState(
        targetValue = extracted.secondary,
        animationSpec = tween(durationMillis = 1200),
        label = "paletteSecondary",
    )
    val glowColor by animateColorAsState(
        targetValue = extracted.glow,
        animationSpec = tween(durationMillis = 1200),
        label = "paletteGlow",
    )
    val tintWhiteColor by animateColorAsState(
        targetValue = extracted.tintWhite,
        animationSpec = tween(durationMillis = 1200),
        label = "paletteTintWhite",
    )

    return remember(primaryColor, secondaryColor, glowColor, tintWhiteColor) {
        AlbumPaletteColors(
            primary = primaryColor,
            secondary = secondaryColor,
            glow = glowColor,
            tintWhite = tintWhiteColor,
        )
    }
}

/**
 * Blurred, darkened album art layered with a slow drifting animated gradient using colors
 * extracted via [Palette] and finished with a subtle vignette.
 *
 * All brushes are cached via [remember] and motion is driven strictly through [graphicsLayer]
 * transforms so zero objects are allocated in the draw path at 60 fps.
 */
@Composable
fun KineticPaletteBackdrop(
    albumArt: Bitmap?,
    modifier: Modifier = Modifier,
    paletteColors: AlbumPaletteColors = rememberAlbumPaletteColors(albumArt),
) {
    val primaryColor = paletteColors.primary
    val secondaryColor = paletteColors.secondary
    val glowColor = paletteColors.glow

    val downscaledBitmap = remember(albumArt) {
        albumArt?.let { source ->
            runCatching { Bitmap.createScaledBitmap(source, 32, 32, true) }.getOrNull()
        }?.asImageBitmap()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "kineticBackdropDrift")
    val orbitAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 22_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orbitAngle",
    )
    val counterAngle by infiniteTransition.animateFloat(
        initialValue = (2.0 * PI).toFloat(),
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 29_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "counterAngle",
    )

    // Pre-allocated brushes (only recreated when track palette colors animate)
    val primaryBlobBrush = remember(primaryColor, glowColor) {
        Brush.radialGradient(
            colors = listOf(
                glowColor.copy(alpha = 0.50f),
                primaryColor.copy(alpha = 0.28f),
                Color.Transparent,
            )
        )
    }
    val secondaryBlobBrush = remember(secondaryColor, primaryColor) {
        Brush.radialGradient(
            colors = listOf(
                secondaryColor.copy(alpha = 0.52f),
                primaryColor.copy(alpha = 0.18f),
                Color.Transparent,
            )
        )
    }
    val vignetteBrush = remember {
        Brush.radialGradient(
            colorStops = arrayOf(
                0.0f to Color.Transparent,
                0.55f to Color(0x3305070B),
                0.85f to Color(0x9904060A),
                1.0f to Color(0xDD030408),
            )
        )
    }
    val darkenWashBrush = remember {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color(0xAA05070B),
                0.35f to Color(0x7306080E),
                0.70f to Color(0x8006080E),
                1.0f to Color(0xCC040509),
            )
        )
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 44.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF05070B)),
    ) {
        // 1. Blurred, darkened album art base
        if (downscaledBitmap != null) {
            Image(
                bitmap = downscaledBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.36f)
                    .then(blurModifier),
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_album_placeholder_1796494502061),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(0.28f)
                    .then(blurModifier),
            )
        }

        // 2. Slow drifting Palette color auras moved exclusively via graphicsLayer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.65f
                    scaleY = 1.65f
                    translationX = cos(orbitAngle) * size.width * 0.22f
                    translationY = sin(orbitAngle) * size.height * 0.18f - size.height * 0.08f
                }
                .background(primaryBlobBrush),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.55f
                    scaleY = 1.55f
                    translationX = cos(counterAngle) * size.width * 0.24f
                    translationY = sin(counterAngle) * size.height * 0.20f + size.height * 0.14f
                }
                .background(secondaryBlobBrush),
        )

        // 3. Darkening atmospheric wash + subtle radial vignette
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(darkenWashBrush),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(vignetteBrush),
        )
    }
}
