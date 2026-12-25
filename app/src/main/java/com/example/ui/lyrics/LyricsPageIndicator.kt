package com.example.ui.lyrics

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Brief, understated two-dot pager indicator shown briefly on open and after page switches.
 */
@Composable
fun LyricsPageIndicator(
    currentPage: Int,
    pageCount: Int,
    visible: Boolean,
    contentDesc: String,
    modifier: Modifier = Modifier,
) {
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible) 180 else 420),
        label = "lyricsPageIndicatorAlpha",
    )

    if (alpha <= 0.01f) return

    Row(
        modifier = modifier
            .alpha(alpha)
            .semantics { contentDescription = contentDesc },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0 until pageCount) {
            val active = i == currentPage
            Box(
                modifier = Modifier
                    .size(if (active) 7.dp else 5.dp)
                    .background(
                        color = if (active) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.36f),
                        shape = CircleShape,
                    ),
            )
        }
    }
}
