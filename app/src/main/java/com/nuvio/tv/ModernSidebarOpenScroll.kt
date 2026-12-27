package com.nuvio.tv

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

/** How long after the menu opens a scroll to the highlighted page jumps instead of gliding. */
private const val OPEN_SNAP_MS = 600L

/**
 * Fork: the modern side menu's pages are laid out afresh, from the top, each time it opens. With a page further down
 * highlighted (Sports, say), focus going to it scrolled the list down to it with the usual glide, so the menu looked
 * like it raced down to the tab. Right after opening the list is put at that page at once; moving about inside the
 * open menu still glides.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ModernSidebarOpenScroll(content: @Composable () -> Unit) {
    val default = LocalBringIntoViewSpec.current
    val spec = remember(default) {
        val openedAt = android.os.SystemClock.uptimeMillis()
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            private val instant: AnimationSpec<Float> = snap()
            override val scrollAnimationSpec: AnimationSpec<Float>
                get() = if (android.os.SystemClock.uptimeMillis() - openedAt < OPEN_SNAP_MS) instant
                else default.scrollAnimationSpec
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                default.calculateScrollDistance(offset, size, containerSize)
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
