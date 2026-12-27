package com.nuvio.tv.youtube

import androidx.compose.ui.graphics.Color
import com.nuvio.tv.ui.theme.NuvioPrimitives

/** nuTube's one colour of its own is YouTube's red, for the live badge. Everything else is Nuvio's theme. */
internal object NuTubeColors {
    val Red = Color(0xFFFF0033) // theme-check: ok (YouTube's own red)
    /** Text and icons on a thumbnail or the video. */
    val OnImage = NuvioPrimitives.white
    /** Shades over pictures (badges, the watched bar's track, the chat's background). */
    val Shade = NuvioPrimitives.black
}
