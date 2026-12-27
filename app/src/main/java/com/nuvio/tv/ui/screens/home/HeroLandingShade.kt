package com.nuvio.tv.ui.screens.home

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * The shading of Modern Home's backdrop, and the shading and colour of the full-screen hero (HeroLandingArt.kt), ported from Vesper Home's Shade and ArtColor
 * (github.com/KC900/vesper-home, GPL-3.0; ArtColor by way of Veil, github.com/trbrnt/Veil, GPL-3.0).
 *
 * A full-screen gradient worked out again for every frame is slow on TV chips. These are painted once into small
 * pictures and stretched over the art, which costs no more than drawing another photo.
 */

internal const val HERO_FADE_WIDTH = 480
internal const val HERO_FADE_HEIGHT = 270
internal const val HERO_GLOW_WIDTH = 160
internal const val HERO_GLOW_HEIGHT = 90

/** Width of the thumbnail [heroArtColor] reads. */
internal const val HERO_COLOR_SAMPLE_WIDTH = 48

private const val COLOR_CELLS = 6
private const val MIN_CHROMA = 40 // below this a pixel is grey
private const val MIN_BRIGHTNESS = 50 // below this a pixel is shadow
private const val MIN_VOTES = 0.6f // about one pure-coloured pixel; less than that and the art is grey

/** 4x4 ordered dither: turns the visible steps of a long faint gradient into a grain too fine to see. */
private val dither = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    .map { (it + 0.5f) / 16f - 0.5f }.toFloatArray()

/** 0 below [from], 1 above [to], an S-curve in between. */
internal fun smoothStep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun shadePixel(alpha: Float, x: Int, y: Int, rgb: Int): Int {
    val a = (alpha * 255f + dither[(y and 3) * 4 + (x and 3)]).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (rgb and 0xFFFFFF)
}

/**
 * The dark fade over the art, in the page's [background]. Left: strong at the edge and gone by 62% of the width, so
 * the subject stays lit. Top: a touch, for the top bar. Bottom: from the middle down, nearly solid behind the rows.
 */
internal fun heroFadePixels(width: Int, height: Int, background: Int): IntArray {
    val left = FloatArray(width) { x -> 0.86f * (1f - smoothStep(0f, 0.62f, x / (width - 1f))) }
    return IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        val down = y / (height - 1f)
        val vertical = max(0.32f * (1f - smoothStep(0f, 0.16f, down)), 0.94f * smoothStep(0.5f, 0.97f, down))
        shadePixel(left[x] + vertical - left[x] * vertical, x, y, background)
    }
}

private val modernSideStops = arrayOf(0f to 1f, 0.22f to 0.86f, 0.46f to 0.56f, 0.76f to 0.16f, 1f to 0f)
private val modernSideStopsFull = arrayOf(0f to 1f, 0.22f to 0.90f, 0.46f to 0.80f, 0.76f to 0.42f, 1f to 0f)
private val modernBottomStops = arrayOf(0f to 0f, 0.40f to 0.25f, 0.75f to 0.65f, 1f to 1f)
private val modernBottomStopsFull = arrayOf(0f to 0f, 0.30f to 0.35f, 0.60f to 0.75f, 1f to 1f)

private fun alphaAt(stops: Array<Pair<Float, Float>>, x: Float): Float {
    if (x <= 0f) return stops.first().second
    val i = stops.indexOfFirst { x < it.first }
    if (i < 0) return stops.last().second
    val (from, a) = stops[i - 1]
    val (to, b) = stops[i]
    return a + (b - a) * (x - from) / (to - from)
}

/** Modern Home's shade over its backdrop, in the page's [background]: from the side the text is on, and at the bottom. */
internal fun modernHeroShadePixels(width: Int, height: Int, background: Int, fullScreen: Boolean, rtl: Boolean): IntArray {
    val sideEnd = if (fullScreen) 0.65f else 0.45f
    val bottomStart = if (fullScreen) 0.64f else 0.82f
    val side = FloatArray(width) { x ->
        val across = x / (width - 1f)
        alphaAt(if (fullScreen) modernSideStopsFull else modernSideStops, (if (rtl) 1f - across else across) / sideEnd)
    }
    val bottom = FloatArray(height) { y ->
        alphaAt(if (fullScreen) modernBottomStopsFull else modernBottomStops, (y / (height - 1f) - bottomStart) / (1f - bottomStart))
    }
    return IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        shadePixel(side[x] + bottom[y] - side[x] * bottom[y], x, y, background)
    }
}

internal fun bakeModernHeroShade(background: Color, fullScreen: Boolean, rtl: Boolean): ImageBitmap = bitmapOf(
    modernHeroShadePixels(HERO_FADE_WIDTH, HERO_FADE_HEIGHT, background.toArgb(), fullScreen, rtl), HERO_FADE_WIDTH, HERO_FADE_HEIGHT
)

/** A soft oval of [color] rising from the bottom left corner: 16% strong at its centre, nothing at its rim. */
internal fun heroGlowPixels(width: Int, height: Int, color: Int): IntArray = IntArray(width * height) { i ->
    val x = i % width
    val y = i / width
    val dx = (x - 0.2f * width) / (0.6f * width)
    val dy = (y - height) / (1.05f * height)
    val d = sqrt(dx * dx + dy * dy)
    if (d >= 1.1f) 0
    else shadePixel(0.16f * exp(-3.8f * d * d) * (1f - smoothStep(0.75f, 1.1f, d)), x, y, color)
}

internal fun bakeHeroFade(background: Color): ImageBitmap =
    bitmapOf(heroFadePixels(HERO_FADE_WIDTH, HERO_FADE_HEIGHT, background.toArgb()), HERO_FADE_WIDTH, HERO_FADE_HEIGHT)

internal fun bakeHeroGlow(color: Int): ImageBitmap =
    bitmapOf(heroGlowPixels(HERO_GLOW_WIDTH, HERO_GLOW_HEIGHT, color), HERO_GLOW_WIDTH, HERO_GLOW_HEIGHT)

private fun bitmapOf(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

/**
 * The colour that gives a picture its character, or null when it is essentially grey. Each pixel votes for its cell of
 * a 6x6x6 colour cube, by its colourfulness squared times its brightness: a small red title outvotes a big grey sky,
 * and shadows hardly count. Cells get half their neighbours' votes too, so a colour on a cell's border isn't split.
 */
internal fun heroArtColor(pixels: IntArray): Int? {
    val n = COLOR_CELLS
    val votes = FloatArray(n * n * n)
    val sums = Array(3) { FloatArray(n * n * n) }
    fun cell(r: Int, g: Int, b: Int) = (r * n + g) * n + b
    for (pixel in pixels) {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val brightest = maxOf(r, g, b)
        val chroma = brightest - minOf(r, g, b)
        if (chroma < MIN_CHROMA || brightest < MIN_BRIGHTNESS) continue
        val vote = (chroma / 255f) * (chroma / 255f) * (brightest / 255f)
        val cell = cell(r * n / 256, g * n / 256, b * n / 256)
        votes[cell] += vote
        sums[0][cell] += vote * r
        sums[1][cell] += vote * g
        sums[2][cell] += vote * b
    }
    fun votesAt(r: Int, g: Int, b: Int) = if (r in 0 until n && g in 0 until n && b in 0 until n) votes[cell(r, g, b)] else 0f
    var best = -1
    var bestScore = MIN_VOTES
    for (r in 0 until n) for (g in 0 until n) for (b in 0 until n) {
        val cell = cell(r, g, b)
        if (votes[cell] <= 0f) continue
        val score = votes[cell] + 0.5f * (
            votesAt(r - 1, g, b) + votesAt(r + 1, g, b) + votesAt(r, g - 1, b) +
                votesAt(r, g + 1, b) + votesAt(r, g, b - 1) + votesAt(r, g, b + 1)
            )
        if (score > bestScore) {
            bestScore = score
            best = cell
        }
    }
    if (best < 0) return null
    return rgb(sums[0][best] / votes[best], sums[1][best] / votes[best], sums[2][best] / votes[best])
}

/** [color] as an accent on the dark art: full brightness, then paled until it is easy to read, never neon. */
internal fun heroAccent(color: Int): Int {
    val (r, g, b) = atFullBrightness(color)
    val light = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
    val pale = max(0.2f, if (light >= 0.5f) 0f else (0.5f - light) / (1f - light))
    return rgb(r + (255f - r) * pale, g + (255f - g) * pale, b + (255f - b) * pale)
}

/** [color] for the glow: full brightness, pale ones made clearly a colour and the purest softened, all equally gentle. */
internal fun heroGlowColor(color: Int): Int {
    val (r, g, b) = atFullBrightness(color)
    val colourful = (255f - minOf(r, g, b)) / 255f
    if (colourful <= 0.001f) return rgb(r, g, b)
    val k = colourful.coerceIn(0.5f, 0.88f) / colourful
    return rgb(255f - (255f - r) * k, 255f - (255f - g) * k, 255f - (255f - b) * k)
}

private fun atFullBrightness(color: Int): Triple<Float, Float, Float> {
    val r = ((color shr 16) and 0xFF).toFloat()
    val g = ((color shr 8) and 0xFF).toFloat()
    val b = (color and 0xFF).toFloat()
    val k = 255f / maxOf(1f, r, g, b)
    return Triple(r * k, g * k, b * k)
}

private fun rgb(r: Float, g: Float, b: Float): Int =
    (0xFF shl 24) or (r.roundToInt().coerceIn(0, 255) shl 16) or (g.roundToInt().coerceIn(0, 255) shl 8) or b.roundToInt().coerceIn(0, 255)
