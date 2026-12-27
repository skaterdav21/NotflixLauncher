package com.nuvio.tv.core.apps

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

/**
 * The commonest hue among [art]'s colourful pixels, brightened enough to glow: YouTube's red, not the pink an
 * average with its white would give. Null when hardly any of the art is colourful (grey, black and white).
 * Fork file, shared by the Apps row's App Colour backdrop and the radio cards' backdrop on Home.
 */
internal fun mainColour(art: Bitmap): Color? {
    val readable = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && art.config == Bitmap.Config.HARDWARE) {
        art.copy(Bitmap.Config.ARGB_8888, false) ?: return null
    } else art
    if (readable.width <= 0 || readable.height <= 0) return null
    val buckets = 12 // 30° of hue each, red's centred on 0°
    val weight = FloatArray(buckets)
    val red = FloatArray(buckets)
    val green = FloatArray(buckets)
    val blue = FloatArray(buckets)
    val hsv = FloatArray(3)
    var samples = 0
    val stepX = (readable.width / 24).coerceAtLeast(1)
    val stepY = (readable.height / 24).coerceAtLeast(1)
    for (y in 0 until readable.height step stepY) for (x in 0 until readable.width step stepX) {
        val pixel = readable.getPixel(x, y)
        if (android.graphics.Color.alpha(pixel) < 128) continue
        samples++
        android.graphics.Color.colorToHSV(pixel, hsv)
        if (hsv[1] < 0.35f || hsv[2] < 0.25f) continue
        val i = (((hsv[0] + 15f) / 30f).toInt()) % buckets
        val w = hsv[1] * hsv[2]
        weight[i] += w
        red[i] += android.graphics.Color.red(pixel) * w
        green[i] += android.graphics.Color.green(pixel) * w
        blue[i] += android.graphics.Color.blue(pixel) * w
    }
    if (readable !== art) readable.recycle()
    val best = weight.indices.maxByOrNull { weight[it] } ?: return null
    if (samples == 0 || weight[best] < samples * 0.05f) return null
    val w = weight[best]
    android.graphics.Color.RGBToHSV((red[best] / w).toInt(), (green[best] / w).toInt(), (blue[best] / w).toInt(), hsv)
    return Color.hsv(hsv[0], hsv[1].coerceAtLeast(0.6f), hsv[2].coerceIn(0.7f, 0.95f))
}
