package com.nuvio.tv.music

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.nuvio.tv.ui.theme.NuvioPrimitives
import com.nuvio.tv.ui.theme.NuvioTheme

/** Music's colours by what they are for, all from Nuvio's theme, so Classic, Glass and every accent colour apply. */
internal object MusicPalette {
    val background: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.Background
    /** Panels and cards that hold other things. */
    val surface: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.BackgroundElevated
    /** Rows, tiles and icons' circles on the page or on a panel. */
    val surfaceRaised: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.BackgroundCard
    val border: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.Border
    val text: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.TextPrimary
    val textSecondary: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.TextSecondary
    val textMuted: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.TextTertiary
    /** The theme colour: what is playing, connected, chosen or done. */
    val accent: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.Secondary
    val onAccent: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.OnSecondary
    /** The theme colour as a quiet fill: the playing row, an icon's circle. */
    val accentSoft: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.Secondary.copy(alpha = 0.18f)
    /** Failed, locked, declined. */
    val error: Color
        @Composable @ReadOnlyComposable get() = NuvioTheme.colors.Error
}

/** Music's fixed white and black, named for what they're for. */
internal object MusicLook {
    /** Text and icons on artwork and video; glass fills and hairlines with a low alpha. */
    val OnImage = NuvioPrimitives.white
    /** Shades over artwork and video, and the black behind a video. */
    val Shade = NuvioPrimitives.black
    /** The record behind the artwork, and the hole in its middle. */
    val Vinyl = NuvioPrimitives.neutral950
    /** A QR code's background: phones read it best on plain white. */
    val QrPaper = NuvioPrimitives.white
}

/** Black or white, whichever reads on [fill] (the White theme's accent is white). */
internal fun musicInkOn(fill: Color): Color = if (fill.luminance() > 0.5f) MusicLook.Shade else MusicLook.OnImage

/** The record behind the artwork and art that is missing: the card colour shading into a little of the theme's. */
@Composable
@ReadOnlyComposable
internal fun musicAuroraColors(): Pair<Color, Color> {
    val card = NuvioTheme.colors.BackgroundCard
    return card to lerp(card, NuvioTheme.colors.Secondary, 0.35f)
}
