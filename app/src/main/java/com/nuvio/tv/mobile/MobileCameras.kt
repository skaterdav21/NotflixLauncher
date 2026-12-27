package com.nuvio.tv.mobile

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.nuvio.tv.cameras.CamerasPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.components.skinPanel

/** Whether the cameras are open. Kept here, not in the Settings list: that goes away when the phone is turned on its side. */
internal object MobileCameras {
    var open by mutableStateOf(false)
}

/** Settings shows them from its root, so they stay up whichever way the phone is held. */
@Composable
internal fun MobileCamerasHost() {
    if (MobileCameras.open) MobileCamerasDialog { MobileCameras.open = false }
    DisposableEffect(Unit) { onDispose { MobileCameras.open = false } }
}

/** The cameras on a phone, opened from its Settings list: a TV has them behind the gear on Home, which a phone hasn't. */
@Composable
internal fun MobileCamerasDialog(onDismiss: () -> Unit) {
    MobileTouchDialog(onDismissRequest = onDismiss) {
        Box(Modifier.widthIn(max = 480.dp).fillMaxWidth().skinPanel(RoundedCornerShape(NuvioTheme.skin.drawerCorner))) {
            CamerasPanel(firstFocus = remember { FocusRequester() }, onDismiss = onDismiss)
        }
    }
}

/** A finger swiped across: [onStep] with 1 for the next (to the left) or -1 for the one before. */
@Composable
internal fun Modifier.mobileSwipeAcross(onStep: (Int) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val latest = rememberUpdatedState(onStep)
    return pointerInput(Unit) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = { if (total <= -140f) latest.value(1) else if (total >= 140f) latest.value(-1) },
        ) { _, amount -> total += amount }
    }
}
