package com.example.ui.lyrics

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R

/**
 * Renders a soft blurred album-art atmospheric backdrop across all API levels (26+).
 * On Android 12+ (API 31+) hardware blur is applied via [Modifier.blur]; on older devices
 * a smooth low-resolution downscaled bitmap provides an equivalent frosted-ambient blur.
 */
@Composable
fun BlurredAlbumBackdrop(
    albumArt: Bitmap?,
    modifier: Modifier = Modifier,
) {
    val blurredBitmap = remember(albumArt) {
        albumArt?.let { source ->
            runCatching {
                Bitmap.createScaledBitmap(source, 32, 32, true)
            }.getOrNull()
        }?.asImageBitmap()
    }

    val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.blur(radius = 36.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }

    Box(modifier = modifier.fillMaxSize().background(Color(0xFF070A10))) {
        if (blurredBitmap != null) {
            Image(
                bitmap = blurredBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier),
            )
        } else {
            Image(
                painter = painterResource(id = R.drawable.img_album_placeholder_1796494502061),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurModifier),
            )
        }

        // Layered dark concert scrim for legible high-contrast centered typography
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xD6080B12),
                            0.28f to Color(0x9E090D16),
                            0.55f to Color(0xA6090D16),
                            1.0f to Color(0xE806090F),
                        )
                    )
                ),
        )
    }
}
