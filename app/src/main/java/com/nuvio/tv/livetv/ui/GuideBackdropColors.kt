package com.nuvio.tv.livetv.ui

import androidx.compose.ui.graphics.Color

// theme-check: off (a table of colours: the backdrops you can pick, in the app icons' colours)

/** The colours of each guide backdrop (see [GuideBackdrops]), drawn by [drawGuideBackdrop]. */
internal object GuideBackdropColors {
    /** Onyx's soft glows. */
    val OnyxBlue = Color(0xFF2A2F4A)
    val OnyxPlum = Color(0xFF3A2440)
    val OnyxSlate = Color(0xFF1E2A33)

    /** The two glow colours of a choice (the app icon's banner colours). */
    fun glow(key: String): Pair<Color, Color> = when (key) {
        "original" -> Color(0xFF6A4FD0) to Color(0xFF3A2D7A)
        "arctic" -> Color(0xFF2B5FB0) to Color(0xFF3B3C9E)
        "emerald" -> Color(0xFF1FA58B) to Color(0xFF1B6C5F)
        "rose" -> Color(0xFFB05A9A) to Color(0xFF7A3A6E)
        "copper" -> Color(0xFFC8773A) to Color(0xFF8A4A2A)
        else -> Color(0xFF59606E) to Color(0xFF3E5566) // "graphite"
    }

    /** The dark colour under the glows. */
    fun base(key: String): Color = when (key) {
        "onyx" -> Color(0xFF000000)
        "original" -> Color(0xFF0B0A18)
        "arctic" -> Color(0xFF050D1A)
        "emerald" -> Color(0xFF05130F)
        "rose" -> Color(0xFF140711)
        "copper" -> Color(0xFF140B07)
        else -> Color(0xFF0E0F11) // "graphite"
    }
}
