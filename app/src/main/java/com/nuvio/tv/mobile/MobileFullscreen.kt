package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.first

/**
 * What full-screen players do to the phone's orientation, shared so one player can follow another (the next video opens
 * before the last one has gone) without the second taking the first one's landscape for the phone's own.
 *
 * Leaving, the order matters: the cover is drawn first, then the phone is asked to turn, and the cover stays until the
 * turn is over. Asking first let Android's turning animation show the app going round.
 */
internal object MobileOrientationHold {
    private var holders = 0
    private var orientationBefore: Int? = null
    private var rotationAnimationBefore: Int? = null

    fun take(activity: android.app.Activity) {
        holders++
        if (orientationBefore == null) orientationBefore = activity.requestedOrientation
        if (MobileMode.heldView == null) MobileMode.heldView = MobileMode.isMobileView(activity)
        MobileMode.turningBack = false
    }

    fun release(activity: android.app.Activity) {
        holders = (holders - 1).coerceAtLeast(0)
        if (holders > 0) return
        if (isUpright(activity)) {
            turnBack(activity)
            finish(activity)
        } else {
            // No turning animation: Android would show the page behind turning into place.
            val attributes = activity.window.attributes
            if (rotationAnimationBefore == null) rotationAnimationBefore = attributes.rotationAnimation
            attributes.rotationAnimation = android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_JUMPCUT
            activity.window.attributes = attributes
            MobileMode.turningBack = true // MobileRotationCover does the rest
        }
    }

    /** Hands the orientation back; the phone turns now, if it is held (or locked) upright. */
    fun turnBack(activity: android.app.Activity) {
        orientationBefore?.let { activity.requestedOrientation = it }
        orientationBefore = null
    }

    /** The phone has turned (or is staying sideways): the bars, the turning animation and the layout go back to normal. */
    fun finish(activity: android.app.Activity) {
        rotationAnimationBefore?.let { before ->
            val attributes = activity.window.attributes
            attributes.rotationAnimation = before
            activity.window.attributes = attributes
        }
        rotationAnimationBefore = null
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).show(WindowInsetsCompat.Type.systemBars())
        MobileMode.heldView = null
        MobileMode.turningBack = false
    }

    private fun isUpright(activity: android.app.Activity): Boolean =
        activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
}

/** While [active] on a phone: landscape, no status or navigation bar. Puts the orientation back when it ends. */
@Composable
fun MobileFullscreenLandscape(active: Boolean = true) {
    val activity = LocalContext.current as? android.app.Activity
    val phone = rememberIsPhoneDevice()
    DisposableEffect(activity, phone, active) {
        if (activity == null || !phone || !active) return@DisposableEffect onDispose {}
        MobileOrientationHold.take(activity)
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { MobileOrientationHold.release(activity) }
    }
}

/**
 * While [active] on a phone: the screen turns as the phone is held, and the phone view stays (even sideways); the
 * status and navigation bars hide while [fullScreen]. [sideways] picks a side whatever way the phone is held (a
 * full-screen button, for a phone whose rotation is locked): true sideways, false upright, null as it is held.
 * Puts the orientation back when it ends.
 */
@Composable
fun MobileFullscreenFollowRotation(active: Boolean, fullScreen: Boolean, sideways: Boolean? = null) {
    val activity = LocalContext.current as? android.app.Activity
    val phone = rememberIsPhoneDevice()
    DisposableEffect(activity, phone, active) {
        if (activity == null || !phone || !active) return@DisposableEffect onDispose {}
        MobileOrientationHold.take(activity)
        onDispose { MobileOrientationHold.release(activity) }
    }
    DisposableEffect(activity, phone, active, sideways) {
        if (activity != null && phone && active) {
            activity.requestedOrientation = when (sideways) {
                true -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                false -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                null -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            }
        }
        onDispose {}
    }
    DisposableEffect(activity, phone, active, fullScreen) {
        if (activity != null && phone && active) {
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullScreen) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {}
    }
}

/** A swipe up (or down) with a finger on a phone: [onUp] / [onDown], e.g. next and previous channel. */
@Composable
fun Modifier.mobileSwipeVertical(onUp: () -> Unit, onDown: () -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val up = rememberUpdatedState(onUp)
    val down = rememberUpdatedState(onDown)
    return pointerInput(Unit) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (total <= -140f) up.value() else if (total >= 140f) down.value()
                total = 0f
            },
            onDragCancel = { total = 0f },
            onVerticalDrag = { _, delta -> total += delta },
        )
    }
}

/** The turn itself, once the screen is upright: Android is still settling the windows for this long. */
private const val TURN_SETTLE_MS = 350L

/** No turn after this long: the phone is being held sideways, so the app stays sideways. */
private const val TURN_GIVE_UP_MS = 900L

/**
 * Covers the phone while it turns back upright after a full-screen player ([MobileMode.turningBack]), then lets
 * the layout follow the screen again. Gives up after a moment in case the phone stays sideways. Over the whole
 * app (MainActivity), so it is there whichever layout the player was opened from. Does nothing on a TV.
 *
 * @param route the page now on screen: a player still holding the phone sideways but no longer the page shown is
 * closing, and the page behind it would be seen sideways, so the cover comes up at once.
 */
@Composable
fun MobileRotationCover(route: String?) {
    if (!rememberIsPhoneDevice()) return
    val activity = LocalContext.current as? android.app.Activity
    val liveFull = com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState().value
    val leaving = MobileMode.hold && !liveFull && route?.substringBefore('?')?.substringBefore('/') !in routesHoldingLandscape
    val upright = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val turning = MobileMode.turningBack || (leaving && !upright)
    val uprightNow = rememberUpdatedState(upright)
    androidx.compose.runtime.LaunchedEffect(MobileMode.turningBack, activity) {
        if (!MobileMode.turningBack || activity == null) return@LaunchedEffect
        repeat(2) { androidx.compose.runtime.withFrameNanos { } } // The cover is on screen before the phone turns
        MobileOrientationHold.turnBack(activity)
        val turned = kotlinx.coroutines.withTimeoutOrNull(TURN_GIVE_UP_MS) {
            androidx.compose.runtime.snapshotFlow { uprightNow.value }.first { it }
        } == true
        if (turned) kotlinx.coroutines.delay(TURN_SETTLE_MS)
        MobileOrientationHold.finish(activity)
    }
    // Sideways the app is the TV layout, which has no room for the status bar: it lay over the top buttons.
    // The upright layout shows it again (MobileScaffold); a player looks after the bars itself.
    val hold = MobileMode.hold
    DisposableEffect(activity, upright, hold) {
        if (activity != null && !upright && !hold) {
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).run {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.statusBars())
            }
        }
        onDispose {}
    }
    // Back too waits for the turn: a second press in the middle of it left the page behind stuck half open.
    androidx.activity.compose.BackHandler(enabled = turning) {}
    if (turning) CoverSurface()
}

/** For a page that shows its own full-screen player (the guide): the same cover, from the very frame the player goes. */
@Composable
fun MobileLeavingCover() {
    if (rememberIsPhoneDevice() && MobileMode.hold &&
        androidx.compose.ui.platform.LocalConfiguration.current.orientation != android.content.res.Configuration.ORIENTATION_PORTRAIT
    ) CoverSurface()
}

@Composable
private fun CoverSurface() {
    androidx.compose.foundation.layout.Box(
        Modifier.fillMaxSize().background(com.nuvio.tv.ui.theme.NuvioTheme.colors.Background)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }
    )
}
