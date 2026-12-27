// theme-check: off: puts right a theme's own colours
package com.nuvio.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

/*
 * The app's text is white and its pages are dark, so a theme someone made (docs/THEME_FILES.md) could hide its own words or
 * its highlight. These move such a colour just far enough; one that can be read already stays exactly as it was picked.
 */

/** How well [a] is told apart from [b], 1 to 21. */
internal fun contrast(a: Color, b: Color): Float {
    val one = a.luminance() + 0.05f
    val other = b.luminance() + 0.05f
    return if (one > other) one / other else other / one
}

private const val READ = 4.5f
private const val SEEN = 3f
private const val STEP = 0.05f

/** This colour as a surface over [page], darkened until white text on it can be read; as see-through as it was. */
internal fun Color.asSurface(page: Color): Color {
    var c = this
    repeat(40) {
        if (contrast(Color.White, c.compositeOver(page)) >= READ) return c
        c = lerp(c, Color.Black, STEP * 2).copy(alpha = alpha)
    }
    return Color.Black
}

/** This colour as text or a line on [surface], lightened until it stands out [enough]. */
private fun Color.onDark(surface: Color, enough: Float): Color {
    var c = this
    repeat(80) {
        if (contrast(c.compositeOver(surface), surface) >= enough) return c
        c = lerp(c, Color.White, STEP)
    }
    return Color.White
}

/** This colour as text on [fill], which can be light or dark. */
private fun Color.on(fill: Color): Color = when {
    contrast(this, fill) >= READ -> this
    contrast(Color.White, fill) >= contrast(Color.Black, fill) -> Color.White
    else -> Color.Black
}

internal fun ThemeColorPalette.readable(): ThemeColorPalette {
    val page = background.copy(alpha = 1f).asSurface(Color.Black)
    fun Color.surface() = asSurface(page)
    val card = backgroundCard.surface()
    val solidCard = card.compositeOver(page)
    val accent = secondary.copy(alpha = 1f).onDark(solidCard, SEEN)
    val ring = focusRing.copy(alpha = 1f).onDark(solidCard, SEEN)
    return copy(
        secondary = accent,
        onSecondary = onSecondary.copy(alpha = 1f).on(accent),
        onSecondaryVariant = onSecondaryVariant.copy(alpha = 1f).on(secondaryVariant),
        accentGradient = accentGradient.map { it.copy(alpha = 1f).onDark(solidCard, SEEN) },
        focusRing = ring,
        focusRingGradient = focusRingGradient.map { it.copy(alpha = 1f).onDark(solidCard, SEEN) },
        focusBackground = focusBackground.asSurface(solidCard),
        background = page,
        backgroundElevated = backgroundElevated.surface(),
        backgroundCard = card,
        surface = surface.surface(),
        surfaceVariant = surfaceVariant.surface(),
        panel = panel.surface(),
        field = field.surface(),
        menu = menu.surface(),
        modal = modal.surface(),
        playerOverlay = playerOverlay.surface()
    )
}

/** The colours beside the palette that have to be read on it. */
internal class ReadableOn(palette: ThemeColorPalette) {
    val page = palette.background
    private val card = palette.backgroundCard.compositeOver(page)

    fun text(color: Color) = color.copy(alpha = 1f).onDark(card, READ)
    fun quietText(color: Color) = color.copy(alpha = 1f).onDark(card, SEEN)
    fun ring(color: Color) = color.copy(alpha = 1f).onDark(card, SEEN)
    fun surface(color: Color) = color.asSurface(page)

    /** A highlighted entry stands out from the card, and its words from it. */
    fun entry(entry: SkinNavEntry, stands: Boolean): SkinNavEntry {
        val fill = if (stands) entry.fill.copy(alpha = 1f).onDark(card, SEEN) else entry.fill
        return SkinNavEntry(fill, entry.content.copy(alpha = 1f).on(fill.compositeOver(card)))
    }

    fun ink(color: Color, button: Color) = color.copy(alpha = 1f).on(button.compositeOver(page))
}
