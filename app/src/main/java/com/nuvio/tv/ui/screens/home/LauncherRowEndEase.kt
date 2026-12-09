package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

/**
 * Launcher: Home's rows keep the focused card at the row's start. Near the end of a row that asks for more scroll
 * than is left, and the scroll animation was cut off mid-flight at the row's end: a hard stop just as focus starts
 * walking right to the last cards. Asking for at most what is left lets the same animation ease into the end.
 */
@Composable
internal fun rememberRowEndEase(spec: BringIntoViewSpec, state: LazyListState): BringIntoViewSpec {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(spec, state, rtl) {
        if (rtl) spec else {
            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            object : BringIntoViewSpec {
                override val scrollAnimationSpec: AnimationSpec<Float> = spec.scrollAnimationSpec

                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val distance = spec.calculateScrollDistance(offset, size, containerSize)
                    return if (distance > 0f) distance.coerceAtMost(scrollLeft(state)) else distance
                }
            }
        }
    }
}

/** How far the row can still scroll forward: exact once its last card is laid out, otherwise unlimited. */
private fun scrollLeft(state: LazyListState): Float {
    val info = state.layoutInfo
    val last = info.visibleItemsInfo.lastOrNull() ?: return Float.MAX_VALUE
    if (last.index != info.totalItemsCount - 1) return Float.MAX_VALUE
    return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).coerceAtLeast(0).toFloat()
}
