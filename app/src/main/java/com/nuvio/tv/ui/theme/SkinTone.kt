// theme-check: off: works out a theme's own colours
package com.nuvio.tv.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/*
 * A theme's colours, written down as values (docs/THEMES.md). A colour is either typed in or worked out from the accent
 * picked in Settings, and there is no code in a theme: only these.
 */

/** One colour of a theme. */
@Immutable
sealed interface SkinTone {
    /** The same whatever the accent is. */
    data class Fixed(val color: Color) : SkinTone

    /** The accent, lightened until it can be seen on a nearly black page. */
    data object Accent : SkinTone

    /** The accent's ring, lightened the same way. */
    data object Ring : SkinTone

    /** A tone of the accent's hue, [turn] degrees further round the colour wheel. */
    data class Hue(val saturation: Float, val lightness: Float, val turn: Float = 0f) : SkinTone

    /** [part] of the way from one colour to the other. */
    data class Mix(val from: SkinTone, val to: SkinTone, val part: Float) : SkinTone

    /** [tone] at another strength. */
    data class Clear(val tone: SkinTone, val alpha: Float) : SkinTone
}

/** A colour, or several running into each other: from the top down, or from corner to corner ([diagonal]). */
@Immutable
data class SkinPaint(val stops: List<Pair<Float, SkinTone>>, val diagonal: Boolean = false) {
    constructor(tone: SkinTone) : this(listOf(0f to tone))
    constructor(top: SkinTone, bottom: SkinTone) : this(listOf(0f to top, 1f to bottom))
}

/** The page's background, lit in places: how much of [light] is mixed in, from corner to corner. */
@Immutable
data class SkinPageLight(val light: Color, val stops: List<Pair<Float, Float>>) {
    /** Pure Black stays black. */
    fun brush(background: Color): Brush =
        if (background == Color.Black) SolidColor(background)
        else Brush.linearGradient(*stops.map { (at, part) -> at to lerp(background, light, part) }.toTypedArray(), start = Offset.Zero, end = Offset.Infinite)
}

/** Works out a theme's [SkinTone]s for one accent. */
internal class SkinToneMixer(private val base: ThemeColorPalette) {
    // White and grey have no hue to follow.
    private val hue = if (base.secondary.isGrey()) DEFAULT_HUE else base.secondary.hue()

    fun color(tone: SkinTone): Color = when (tone) {
        is SkinTone.Fixed -> tone.color
        SkinTone.Accent -> base.secondary.readable()
        SkinTone.Ring -> base.focusRing.readable()
        is SkinTone.Hue -> Color.hsl((hue + tone.turn) % 360f, tone.saturation, tone.lightness)
        is SkinTone.Mix -> lerp(color(tone.from), color(tone.to), tone.part)
        is SkinTone.Clear -> color(tone.tone).copy(alpha = tone.alpha)
    }

    fun brush(paint: SkinPaint): Brush = brush(paint) { it }

    /** [fix] puts right each of its colours. */
    fun brush(paint: SkinPaint, fix: (Color) -> Color): Brush {
        val stops = paint.stops.map { (at, tone) -> at to fix(color(tone)) }.toTypedArray()
        return when {
            stops.size == 1 -> SolidColor(stops[0].second)
            paint.diagonal -> Brush.linearGradient(*stops, start = Offset.Zero, end = Offset.Infinite)
            else -> Brush.verticalGradient(*stops)
        }
    }

    companion object {
        /** Used where the accent is white or grey. */
        const val DEFAULT_HUE = 252f
    }
}

internal fun Color.readable(): Color {
    var c = this
    while (c.luminance() < 0.30f) c = lerp(c, Color.White, 0.08f)
    return c
}

/** 0 to 360. */
internal fun Color.hue(): Float {
    val max = maxOf(red, green, blue)
    val range = max - minOf(red, green, blue)
    if (range == 0f) return 0f
    val sixth = when (max) {
        red -> (green - blue) / range
        green -> (blue - red) / range + 2f
        else -> (red - green) / range + 4f
    }
    return (sixth * 60f + 360f) % 360f
}

/** White, black, or too grey to have a hue worth using. */
internal fun Color.isGrey(): Boolean = maxOf(red, green, blue) - minOf(red, green, blue) < 0.12f
