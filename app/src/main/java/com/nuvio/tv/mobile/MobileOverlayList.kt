package com.nuvio.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.nuvio.tv.livetv.ui.spokenTap

/**
 * Touch for Live TV's list over the video ([com.nuvio.tv.livetv.ui.LiveTvOverlayMode]), whose remote moves a cursor
 * drawn by hand: a tap or a long press on a row says which [Part] and which row of it.
 */
internal class OverlayTouch(val onTap: (Part, Int) -> Unit, val onHold: (Part, Int) -> Unit) {
    enum class Part { GROUP, CHANNEL, SHOW, DATE, BUTTON, OPEN_GROUPS, OPEN_SCHEDULE }
}

private val LocalOverlayTouch = compositionLocalOf<OverlayTouch?> { null }

/** Gives [content]'s rows their touch on a phone; Back goes to the channels first when [inside]. */
@Composable
internal fun MobileOverlayTouch(touch: OverlayTouch, inside: Boolean, onChannels: () -> Unit, content: @Composable () -> Unit) {
    if (!rememberIsPhoneDevice()) { content(); return }
    BackHandler(enabled = inside, onBack = onChannels)
    CompositionLocalProvider(LocalOverlayTouch provides touch, content = content)
}

/** A row of the list: [part]'s row [index]. No-op on a TV. */
@Composable
internal fun Modifier.overlayTap(part: OverlayTouch.Part, index: Int = 0): Modifier {
    val touch = LocalOverlayTouch.current ?: return this
    val holds = part == OverlayTouch.Part.CHANNEL || part == OverlayTouch.Part.SHOW
    val hold = { touch.onHold(part, index) }
    return mobileTap(onClick = { touch.onTap(part, index) }, onLongPress = if (holds) hold else null)
        .spokenTap(Role.Button, onHold = if (holds) hold else null) { touch.onTap(part, index) }
}

/** Behind a panel over the video: a tap beside it runs [onClose]; one on a TV button with no touch of its own presses it. */
@Composable
internal fun Modifier.mobileTapBeside(onClose: () -> Unit): Modifier = mobileTap(onClick = { if (!MobileTouch.tap()) onClose() })

/** The panel itself: a tap on an empty part of it doesn't count as beside it. */
@Composable
internal fun Modifier.mobileTapWithin(): Modifier = mobileTap(onClick = { MobileTouch.tap() })

/** Phone held sideways with the side menu [open]: a tap beside the menu closes it (the TV's Right key), and nothing under it. */
@Composable
internal fun MobileMenuBackdrop(open: Boolean, onClose: () -> Unit) {
    if (open && rememberIsPhoneDevice()) Box(Modifier.fillMaxSize().mobileTap(onClick = onClose))
}
