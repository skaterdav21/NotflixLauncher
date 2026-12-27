package com.nuvio.tv.mobile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/** Home's page is scrolled by finger, hero and rows as one: on a phone or tablet, either way up. */
@Composable
internal fun rememberTouchHome(): Boolean = rememberIsMobileView() || rememberIsPhoneDevice()

/**
 * A swipe sideways on Home's hero: the next title, or the one before. It only watches the touches, so the page under
 * the finger still scrolls. Not below [bottomPx], where the rows start. Nothing on a TV.
 */
@Composable
internal fun Modifier.mobileHeroSwipe(enabled: Boolean = true, bottomPx: () -> Float = { Float.MAX_VALUE }, onSwipe: (forward: Boolean) -> Unit): Modifier {
    if (!enabled || !rememberTouchHome()) return this
    val bottom by rememberUpdatedState(bottomPx)
    val swipe by rememberUpdatedState(onSwipe)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return pointerInput(rtl) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.position.y >= bottom()) return@awaitEachGesture
            var moved = Offset.Zero
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                moved = change.position - down.position
                if (change.pressed) continue
                // Android took the touch away for its own Back swipe: that arrives as an already used "up".
                if (change.isConsumed) return@awaitEachGesture
                break
            }
            if (abs(moved.x) > SWIPE.toPx() && abs(moved.x) > 2f * abs(moved.y)) swipe((moved.x < 0) != rtl)
        }
    }
}

/** How far Home's hero has scrolled up with the rows: past any screen once the first row is gone too. */
internal fun LazyListState.heroScrolledPx(): Float {
    val info = layoutInfo
    if (info.totalItemsCount == 0) return 0f
    return info.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { -it.offset.toFloat() } ?: GONE_PX
}

private val SWIPE = 40.dp
private const val GONE_PX = 100_000f
