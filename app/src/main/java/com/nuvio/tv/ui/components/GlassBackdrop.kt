package com.nuvio.tv.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A frosted copy of whatever is behind a panel, made once when the panel opens.
 *
 * It is captured from the window at a quarter size, blurred in software on a background thread,
 * and then only drawn. Nothing is re-blurred per frame, so scrolling and focus moves stay cheap.
 * The copy is held only while the panel is composed. Returns null until it is ready, and stays
 * null on Android versions without PixelCopy, where the panel keeps its plain glass fill.
 */
@Composable
internal fun rememberGlassBackdrop(): ImageBitmap? {
    val context = LocalContext.current
    val backdrop by produceState<ImageBitmap?>(initialValue = null, key1 = context) {
        val activity = context.findGlassActivity() ?: return@produceState
        value = captureBlurredBackdrop(activity)
    }
    return backdrop
}

/**
 * Draws the frosted copy and a glass tint over it, filling the panel. Put it first inside the
 * panel's box so the content sits on top. Fades in once the copy arrives.
 */
@Composable
internal fun BoxScope.GlassBackdropLayer(backdrop: ImageBitmap?) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(backdrop) {
        if (backdrop != null) fade.animateTo(1f, tween(260))
    }
    if (backdrop == null) return
    Image(
        bitmap = backdrop,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer { alpha = fade.value }
    )
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = fade.value }
            .background(GlassTintOverBlur)
    )
}

/** Quarter size: a blur hides the lost detail, and it keeps the copy small in memory. */
private const val CAPTURE_DIVISOR = 4

private suspend fun captureBlurredBackdrop(activity: Activity): ImageBitmap? {
    // PixelCopy from a window needs API 26; older devices keep the plain glass fill.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    val window = activity.window
    val decor = window.decorView
    val w = decor.width / CAPTURE_DIVISOR
    val h = decor.height / CAPTURE_DIVISOR
    if (w <= 0 || h <= 0) return null

    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val done = CompletableDeferred<Boolean>()
    // PixelCopy scales the window down into the small bitmap as it copies.
    PixelCopy.request(window, bitmap, { result -> done.complete(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
    if (!done.await()) return null

    return withContext(Dispatchers.Default) {
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        blurArgb(pixels, w, h, radius = 3, passes = 2)
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        bitmap.asImageBitmap()
    }
}

/** Separable box blur, horizontal then vertical per pass. Edges are clamped. */
private fun blurArgb(pixels: IntArray, w: Int, h: Int, radius: Int, passes: Int) {
    val tmp = IntArray(pixels.size)
    repeat(passes) {
        for (y in 0 until h) blurLine(pixels, tmp, y * w, 1, w, radius)
        for (x in 0 until w) blurLine(tmp, pixels, x, w, h, radius)
    }
}

private fun blurLine(src: IntArray, dst: IntArray, start: Int, step: Int, count: Int, r: Int) {
    val div = 2 * r + 1
    var a = 0
    var red = 0
    var green = 0
    var blue = 0
    for (i in -r..r) {
        val c = src[start + i.coerceIn(0, count - 1) * step]
        a += c ushr 24
        red += (c shr 16) and 0xFF
        green += (c shr 8) and 0xFF
        blue += c and 0xFF
    }
    for (i in 0 until count) {
        dst[start + i * step] = ((a / div) shl 24) or ((red / div) shl 16) or ((green / div) shl 8) or (blue / div)
        // Slide the window one step: drop the pixel leaving on the left, add the one entering on the right.
        val add = src[start + (i + r + 1).coerceAtMost(count - 1) * step]
        val rem = src[start + (i - r).coerceAtLeast(0) * step]
        a += (add ushr 24) - (rem ushr 24)
        red += ((add shr 16) and 0xFF) - ((rem shr 16) and 0xFF)
        green += ((add shr 8) and 0xFF) - ((rem shr 8) and 0xFF)
        blue += (add and 0xFF) - (rem and 0xFF)
    }
}

private tailrec fun Context.findGlassActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findGlassActivity()
    else -> null
}
