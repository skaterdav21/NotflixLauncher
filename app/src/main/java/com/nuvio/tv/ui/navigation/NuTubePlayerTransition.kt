package com.nuvio.tv.ui.navigation

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.nuvio.tv.youtube.NuTubeHandoff

/**
 * The nuTube page (and Music, for a music video) to the player and back: a quick fade through black instead of a cross-fade, so the page full of
 * thumbnails and the starting player are never drawn together (that overlap made opening a video choppy).
 */
internal object NuTubePlayerTransition {
    private const val OUT_MS = 120
    private const val IN_MS = 200

    fun applies(from: String, to: String): Boolean = NuTubeHandoff.shrinking != null || NuTubeHandoff.growing != null ||
        (isPage(from) && to.startsWith("player/")) || (from.startsWith("player/") && isPage(to))

    private fun isPage(route: String) = route == Screen.YouTube.route || route == Screen.Music.route

    private val slowIn = fadeIn(tween(IN_MS, delayMillis = OUT_MS))
    private val quickOut = fadeOut(tween(OUT_MS))
    private val overPage = fadeIn(tween(IN_MS))
    private val stays = fadeOut(tween(IN_MS), targetAlpha = 1f)

    // To the small window and back, the video never leaves the screen (NuTubeHandoff): no black between.
    val enter: EnterTransition get() = when {
        NuTubeHandoff.shrinking != null -> EnterTransition.None
        NuTubeHandoff.growing != null -> overPage
        else -> slowIn
    }
    val exit: ExitTransition get() = when {
        NuTubeHandoff.shrinking != null -> ExitTransition.None
        NuTubeHandoff.growing != null -> stays
        else -> quickOut
    }
}
