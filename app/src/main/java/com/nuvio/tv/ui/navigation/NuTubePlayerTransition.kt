package com.nuvio.tv.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut

/**
 * The nuTube page to the player and back: a quick fade through black instead of a cross-fade, so the page full of
 * thumbnails and the starting player are never drawn together (that overlap made opening a video choppy).
 */
internal object NuTubePlayerTransition {
    private const val OUT_MS = 120
    private const val IN_MS = 200

    fun applies(from: String, to: String): Boolean =
        (from == Screen.YouTube.route && to.startsWith("player/")) || (from.startsWith("player/") && to == Screen.YouTube.route)

    val enter: EnterTransition = fadeIn(tween(IN_MS, delayMillis = OUT_MS))
    val exit: ExitTransition = fadeOut(tween(OUT_MS))
}
