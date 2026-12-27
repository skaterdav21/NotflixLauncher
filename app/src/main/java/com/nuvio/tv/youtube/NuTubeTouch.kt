package com.nuvio.tv.youtube

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.zIndex
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.mobile.MobileTouch
import com.nuvio.tv.ui.screens.player.PlayerEvent
import com.nuvio.tv.ui.screens.player.PlayerViewModel
import com.nuvio.tv.ui.screens.player.endHeldSpeed
import com.nuvio.tv.ui.screens.player.fillScreen
import com.nuvio.tv.ui.screens.player.startHeldSpeed
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the YouTube apps do on the video itself: twice the speed while a finger, or OK on a remote, is held; double
 * tap to skip, and each tap after it skips again; pinch to fill the screen (sideways).
 */
class NuTubeTouch internal constructor(private val player: PlayerViewModel, private val scope: CoroutineScope) {
    /** Playing at twice the speed right now. */
    var fast by mutableStateOf(false)
        private set
    /** Seconds skipped by the taps so far, below zero backwards; null when there's nothing to say. */
    var skipped by mutableStateOf<Int?>(null)
        private set
    private var skipOver: Job? = null
    private var okHeld: Job? = null
    private var okDown = false

    fun speedUp(): Boolean {
        if (!fast) fast = player.startHeldSpeed()
        return fast
    }

    fun slowDown() {
        if (!fast) return
        fast = false
        player.endHeldSpeed()
    }

    val skipping: Boolean get() = skipped != null

    fun skip(forward: Boolean) {
        if (player.playbackTimeline.value.isLive) return
        val step = if (forward) SKIP_SECONDS else -SKIP_SECONDS
        // The other way starts counting again.
        skipped = (skipped?.takeIf { it > 0 == forward } ?: 0) + step
        player.onEvent(PlayerEvent.OnSeekBy(step * 1000L))
        skipOver?.cancel()
        skipOver = scope.launch { delay(SKIP_MORE_MS); skipped = null }
    }

    fun fill(on: Boolean) = player.fillScreen(on)

    /** OK went down on the video with no buttons showing. True when its release or a hold decides what it does. */
    fun okPressed(repeat: Boolean): Boolean {
        if (repeat) return okDown
        if (!player.uiState.value.isPlaying) return false
        okDown = true
        okHeld?.cancel()
        okHeld = scope.launch { delay(OK_HOLD_MS); speedUp() }
        return true
    }

    /** OK let go: [onShort] when it wasn't held. True when the press was one of [okPressed]'s. */
    fun okReleased(onShort: () -> Unit): Boolean {
        if (!okDown) return false
        okDown = false
        okHeld?.cancel()
        if (fast) slowDown() else onShort()
        return true
    }

    /** Buttons or a panel came up, or the player closes: nothing is held any more. */
    fun letGo() {
        okDown = false
        okHeld?.cancel()
        slowDown()
    }

    private companion object {
        const val SKIP_SECONDS = 10
        /** Taps this close together go on skipping. */
        const val SKIP_MORE_MS = 700L
        const val OK_HOLD_MS = 500L
    }
}

/** For a nuTube video; null for anything else. */
@Composable
internal fun rememberNuTubeTouch(player: PlayerViewModel): NuTubeTouch? {
    if (!player.isYouTubePlayback()) return null
    val scope = rememberCoroutineScope()
    val touch = remember(player) { NuTubeTouch(player, scope) }
    DisposableEffect(touch) { onDispose { touch.letGo() } }
    return touch
}

/** The video under a finger on a phone. [sideways]: full screen, where a pinch fills it. */
@Composable
internal fun Modifier.nuTubeTouch(touch: NuTubeTouch, enabled: Boolean, sideways: Boolean, onTap: () -> Unit): Modifier {
    if (!com.nuvio.tv.mobile.rememberIsPhoneDevice()) return this
    val tap by rememberUpdatedState(onTap)
    val holds by rememberUpdatedState(enabled)
    val pinches by rememberUpdatedState(enabled && sideways)
    val haptics = LocalHapticFeedback.current
    return this
        .pointerInput(touch) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var zoom = 1f
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val two = event.changes.count { it.pressed } > 1
                    if (two && pinches) {
                        touch.slowDown()
                        zoom *= event.calculateZoom()
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (zoom > 1.15f) touch.fill(true) else if (zoom < 0.87f) touch.fill(false)
            }
        }
        .pointerInput(touch) {
            var counted = false // this press already skipped: it isn't also a tap
            detectTapGestures(
                onPress = { at ->
                    counted = touch.skipping
                    if (counted) touch.skip(at.x > size.width / 2f)
                    tryAwaitRelease()
                    touch.slowDown()
                },
                // A TV button drawn over the video (a panel's, a prompt's) comes first.
                onTap = { if (!counted && !MobileTouch.tap()) tap() },
                onDoubleTap = { at -> if (!counted) touch.skip(at.x > size.width / 2f) },
                onLongPress = {
                    if (!MobileTouch.longPress() && holds && touch.speedUp()) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            )
        }
}

/** Says what the finger or OK is doing: "2x" at the top, or the seconds skipped on the side that was tapped. */
@Composable
internal fun BoxScope.NuTubeTouchHints(touch: NuTubeTouch) {
    AnimatedVisibility(
        touch.fast, Modifier.align(Alignment.TopCenter).zIndex(HINTS_Z).padding(top = NuvioTheme.spacing.md), enter = fadeIn(), exit = fadeOut()
    ) { Hint("2x", Icons.Default.FastForward, iconFirst = false) } // theme-check: ok: the same in every language
    var last by remember { mutableStateOf(0) } // Kept while it fades away
    touch.skipped?.let { last = it }
    AnimatedVisibility(
        touch.skipped != null,
        Modifier.align(if (last < 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight).zIndex(HINTS_Z).padding(horizontal = NuvioTheme.spacing.xxl),
        enter = fadeIn(), exit = fadeOut()
    ) {
        val seconds = kotlin.math.abs(last)
        Hint(
            pluralStringResource(R.plurals.iptv_settings_seconds, seconds, seconds),
            if (last < 0) Icons.Default.FastRewind else Icons.Default.FastForward, iconFirst = last < 0
        )
    }
}

@Composable
private fun Hint(text: String, icon: ImageVector, iconFirst: Boolean) {
    Row(
        Modifier.clip(CircleShape).background(NuvioTheme.colors.Background.copy(alpha = 0.7f))
            .padding(horizontal = NuvioTheme.spacing.md, vertical = NuvioTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val picture = @Composable { Icon(icon, contentDescription = null, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(NuvioTheme.spacing.lg)) }
        if (iconFirst) picture()
        Text(text, style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextPrimary, maxLines = 1)
        if (!iconFirst) picture()
    }
}

/** Over the picture, under the player's corner buttons. */
private const val HINTS_Z = 2.7f
