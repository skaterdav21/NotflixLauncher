package com.nuvio.tv.mobile

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/*
 * A video on a phone follows how it is held: sideways it fills the screen, upright it plays at the top with its page
 * under it. A button can pick a side whatever way the phone is held; that lasts until the phone is really held that
 * way, and from then on it follows the phone again.
 */

/** How the phone is really held, from its sensor's [degrees]: true sideways, false upright, null lying flat or in between. */
internal fun heldSideways(degrees: Int): Boolean? = when (degrees) {
    in 0..30, in 330..359 -> false
    in 60..120, in 240..300 -> true
    else -> null
}

/** Android's own Auto-rotate is on; off, the screen stays as it is and only the buttons turn it. */
internal fun autoRotates(context: Context): Boolean =
    runCatching { Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1 }.getOrDefault(false)

/** [onHeld] each time the phone is turned and held sideways (true) or upright (false), while [active] on a phone. */
@Composable
internal fun PhoneHeldEffect(active: Boolean, onHeld: (Boolean) -> Unit) {
    val context = LocalContext.current
    val phone = rememberIsPhoneDevice()
    val held by rememberUpdatedState(onHeld)
    DisposableEffect(active, phone) {
        if (!active || !phone) return@DisposableEffect onDispose {}
        var last: Boolean? = null
        val sensor = object : OrientationEventListener(context) {
            override fun onOrientationChanged(degrees: Int) {
                val now = heldSideways(degrees) ?: return
                if (now == last || !autoRotates(context)) return
                last = now
                held(now)
            }
        }
        if (sensor.canDetectOrientation()) sensor.enable()
        onDispose { sensor.disable() }
    }
}

/** Lets go of a picked side ([sideways]) once the phone is held that way. */
@Composable
internal fun PhoneSideRelease(active: Boolean, sideways: () -> Boolean?, release: () -> Unit) =
    PhoneHeldEffect(active) { if (it == sideways()) release() }

/** Live TV's turn on a phone ([rememberPhoneLiveTurn]). */
internal class PhoneLiveTurn {
    /** The side a button or a tap chose; null as the phone is held. */
    var sideways by mutableStateOf<Boolean?>(null)

    /** Leaving full screen goes by way of the turn: true when [close] waits for the phone to be upright. */
    var waitsToLeave: () -> Boolean = { false }
}

/**
 * Live TV on an upright phone. A channel that is playing ([follows]) turns with the phone: sideways it goes full
 * screen, upright it is back over the channel list. Anything else in full screen (a recording, a game opened from
 * Sports) plays sideways, as before.
 */
@Composable
internal fun rememberPhoneLiveTurn(follows: Boolean, fullscreen: Boolean, setFullscreen: (Boolean) -> Unit): PhoneLiveTurn {
    val turn = remember { PhoneLiveTurn() }
    val on = follows && rememberIsPhoneDevice() && rememberIsMobileView()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val full by rememberUpdatedState(fullscreen)
    val set by rememberUpdatedState(setFullscreen)
    MobileFullscreenLandscape(fullscreen && !on)
    MobileFullscreenFollowRotation(active = on, fullScreen = fullscreen, sideways = turn.sideways)
    PhoneSideRelease(on, { turn.sideways }) { turn.sideways = null }
    // Full screen asked for on an upright phone (a tap, the Home row): the phone turns for it.
    LaunchedEffect(on, fullscreen) {
        if (on && fullscreen && !landscape) turn.sideways = true
        if (!on) turn.sideways = null
    }
    LaunchedEffect(on, landscape) {
        if (!on) return@LaunchedEffect
        if (landscape && !full) set(true) else if (!landscape && full && turn.sideways != true) set(false)
    }
    // Back in full screen: upright first, so the list is never seen sideways. A screen that can't turn leaves anyway.
    var leaving by remember { mutableStateOf(false) }
    turn.waitsToLeave = {
        if (on && landscape && full) { turn.sideways = false; leaving = true; true } else false
    }
    LaunchedEffect(leaving, landscape) {
        if (!leaving) return@LaunchedEffect
        if (landscape) delay(NO_TURN_MS)
        leaving = false
        if (full) set(false)
    }
    return turn
}

/** A screen that hasn't turned by then isn't going to (split screen, a tablet that keeps its side). */
private const val NO_TURN_MS = 1_200L
