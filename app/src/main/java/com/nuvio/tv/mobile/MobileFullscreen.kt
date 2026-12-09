package com.nuvio.tv.mobile

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** While [active] on a phone: landscape, no status or navigation bar. Puts the orientation back when it ends. */
@Composable
fun MobileFullscreenLandscape(active: Boolean = true) {
    val activity = LocalContext.current as? android.app.Activity
    val phone = rememberIsPhoneDevice()
    DisposableEffect(activity, phone, active) {
        if (activity == null || !phone || !active) return@DisposableEffect onDispose {}
        val previous = activity.requestedOrientation
        MobileMode.hold = true
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            MobileMode.hold = false
            activity.requestedOrientation = previous
        }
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
