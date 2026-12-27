package com.nuvio.tv.livetv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.nuvio.tv.ui.theme.NuvioColorScheme
import com.nuvio.tv.ui.theme.NuvioPrimitives

/**
 * The guide follows the app's theme colours (and its black surfaces) without changing its
 * saved backdrop. "Match Theme" (auto) keeps the theme's colours even when AMOLED blacks
 * the app background; only an explicit Onyx backdrop goes solid black.
 */
internal object GuideColors {
    // Resolved drawing key only: never a saved backdrop choice.
    const val BLACK_BACKDROP = "amoled:black"

    fun backdrop(style: String, colors: NuvioColorScheme): String {
        val key = GuideBackdrops.normalize(style)
        if (key == BLACK_BACKDROP) return key
        if (colors.Background == NuvioPrimitives.black && key == "onyx") {
            return BLACK_BACKDROP
        }
        if (key != "auto") return key
        val a = lerp(colors.Secondary, NuvioPrimitives.black, 0.25f)
        val b = lerp(colors.SecondaryVariant, NuvioPrimitives.black, 0.25f)
        return "auto:${a.toArgb().toLong() and 0xFFFFFFFFL}:${b.toArgb().toLong() and 0xFFFFFFFFL}"
    }

    /** The glass on a black theme: just off black, so its edge still shows. */
    private val NearBlack = Color(0xFF0E0E12) // theme-check: ok (the guide's own glass on a black background; no theme shade is this one)

    private fun base(colors: NuvioColorScheme): Color = when {
        colors.BackgroundElevated == NuvioPrimitives.black -> NuvioPrimitives.black
        colors.Background.luminance() < 0.003f -> NearBlack
        else -> colors.Background
    }

    fun surface(colors: NuvioColorScheme, level: String): Color = base(colors).copy(
        alpha = when (level) {
            "solid" -> 0.94f
            "standard" -> 0.50f
            else -> 0.66f
        }
    )

    fun surfaceVariant(colors: NuvioColorScheme, level: String): Color {
        val base = base(colors)
        val raised = if (colors.BackgroundElevated == NuvioPrimitives.black) base else lerp(base, NuvioPrimitives.white, 0.10f)
        return raised.copy(alpha = when (level) {
            "solid" -> 0.96f
            "standard" -> 0.58f
            else -> 0.72f
        })
    }

    fun infoGlass(colors: NuvioColorScheme, level: String): Color = base(colors).copy(
        alpha = when (level) {
            "solid" -> 0.97f
            "darker" -> 0.86f
            else -> 0.66f
        }
    )
}
