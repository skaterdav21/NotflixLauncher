package com.nuvio.tv.core.launcher

import android.content.Context
import coil3.ImageLoader
import coil3.request.maxBitmapSize
import coil3.size.Size

/**
 * Nothing is drawn larger than the screen, so no picture is decoded larger than its longer side (at least 1280 px).
 * Coil's own cap is 4096 px, which a picture loaded without a size reached: the screensaver's title logos, decoded
 * at full size while the TV sits idle on Home.
 */
object LauncherImageLimits {
    fun capToScreen(builder: ImageLoader.Builder, context: Context): ImageLoader.Builder {
        val metrics = context.resources.displayMetrics
        val side = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1280)
        return builder.maxBitmapSize(Size(side, side))
    }
}
