package com.nuvio.tv.ui.components

import coil3.toBitmap
import coil3.request.allowHardware
import coil3.request.SuccessResult
import coil3.request.ImageRequest
import coil3.imageLoader
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A blurred copy of the page: [image] stands for the area [size] at [origin] on the screen. */
internal class Frost(val image: ImageBitmap, val origin: IntOffset, val size: IntSize)

/**
 * A frosted copy of the page behind a floating panel, made once when the panel opens.
 *
 * It is captured from the window at an eighth of its size, blurred in software on a background thread,
 * and then only drawn. Nothing is blurred per frame, so scrolling and focus moves stay cheap.
 * The copy is held only while the panel is composed. Null until it is ready, and always while [enabled] is
 * false or where Android has no PixelCopy (before 8.0): the panel then keeps its plain fill.
 */
@Composable
internal fun rememberFrost(enabled: Boolean): State<Frost?> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val frost = remember(context, enabled) { mutableStateOf<Frost?>(null) }
    // Asked for as the panel is added, before it is first drawn: a panel in the page's own window would
    // otherwise be in its own copy. A LaunchedEffect runs too late for that.
    DisposableEffect(context, enabled) {
        val copy = if (enabled) context.findActivity()?.let { copyWindow(it) } else null
        val job = copy?.let { scope.launch { frost.value = it.frosted() } }
        onDispose { job?.cancel() }
    }
    return frost
}

/** An eighth of the size: the blur hides the lost detail, and the copy of a 1080p screen is about 130 KB. */
private const val CAPTURE_DIVISOR = 8

/** A copy of the window on its way into [bitmap]; [done] says whether it came. */
private class WindowCopy(val bitmap: Bitmap, val origin: IntOffset, val size: IntSize, val done: CompletableDeferred<Boolean>) {
    suspend fun frosted(): Frost? {
        if (!done.await()) return null
        return withContext(Dispatchers.Default) {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            blurArgb(pixels, w, h, radius = 4, passes = 3)
            enrich(pixels)
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
            Frost(bitmap.asImageBitmap(), origin, size)
        }
    }
}

private fun copyWindow(activity: Activity): WindowCopy? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    val decor = activity.window.decorView
    val w = decor.width / CAPTURE_DIVISOR
    val h = decor.height / CAPTURE_DIVISOR
    if (w <= 0 || h <= 0) return null
    val origin = IntArray(2).also { decor.getLocationOnScreen(it) }
    val copy = WindowCopy(
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888),
        IntOffset(origin[0], origin[1]), IntSize(decor.width, decor.height), CompletableDeferred()
    )
    // PixelCopy scales the window down into the small bitmap as it copies. It throws while the window has no surface.
    return runCatching {
        PixelCopy.request(activity.window, copy.bitmap, { copy.done.complete(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        copy
    }.getOrNull()
}

/**
 * A small blurred copy of a picture, to light a page with it: loaded at [ART_WIDTH] pixels, blurred once on a background
 * thread, then only drawn. Null if it can't be loaded.
 */
internal suspend fun blurredArt(context: Context, url: String): ImageBitmap? = withContext(Dispatchers.Default) {
    val request = ImageRequest.Builder(context).data(url).size(ART_WIDTH, ART_WIDTH).allowHardware(false).build()
    val art = (context.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return@withContext null
    val w = ART_WIDTH
    val h = ART_WIDTH * 9 / 16
    // The middle of the picture at the screen's shape.
    val cut = (art.width * 9 / 16).coerceIn(1, art.height)
    val part = Bitmap.createBitmap(art, 0, (art.height - cut) / 2, art.width, cut)
    val small = Bitmap.createScaledBitmap(part, w, h, true)
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    blurArgb(pixels, w, h, radius = 6, passes = 3)
    enrich(pixels)
    Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private const val ART_WIDTH = 96

/** The brightest the frost gets (0 to 255), so a panel's light text stays readable over a white page. */
private const val MAX_LUMA = 135

/** How much stronger colours get, in 256ths: blurring greys them, and glass lives off the colour behind it. */
private const val COLOUR_BOOST = 435

/** Strengthens the colours, then darkens what is brighter than [MAX_LUMA] down to it. */
private fun enrich(pixels: IntArray) {
    for (i in pixels.indices) {
        val c = pixels[i]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val luma = (r * 54 + g * 183 + b * 19) shr 8
        val shown = luma.coerceAtMost(MAX_LUMA)
        fun strong(v: Int) = ((luma + ((v - luma) * COLOUR_BOOST shr 8)) * shown / luma.coerceAtLeast(1)).coerceIn(0, 255)
        pixels[i] = (c and 0xFF000000.toInt()) or (strong(r) shl 16) or (strong(g) shl 8) or strong(b)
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

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
