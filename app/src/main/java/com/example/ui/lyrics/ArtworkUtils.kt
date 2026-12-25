package com.example.ui.lyrics

import android.graphics.Bitmap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Downscales album art bitmaps safely to avoid excessive memory usage or GPU upload churn.
 * Returns null if the bitmap is missing, recycled, or invalid.
 */
object ArtworkUtils {

    const val DEFAULT_MAX_SIZE_PX = 512

    fun downscaleSafely(source: Bitmap?, maxEdgePx: Int = DEFAULT_MAX_SIZE_PX): Bitmap? {
        if (source == null) return null
        return runCatching {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) {
                return@runCatching null
            }
            val safeMax = maxEdgePx.coerceAtLeast(32)
            val longest = max(source.width, source.height)
            if (longest <= safeMax) {
                source
            } else {
                val scale = safeMax.toFloat() / longest.toFloat()
                val targetW = (source.width * scale).roundToInt().coerceAtLeast(1)
                val targetH = (source.height * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(source, targetW, targetH, true)
            }
        }.getOrNull()
    }
}
