package com.nuvio.tv.ui.screens.home

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle

/**
 * Notflix Launcher: moving between Home rows. Each press used to start a new tween from a standstill,
 * so quick presses stopped and restarted the page (abrupt, shaky). This glider keeps the speed it
 * already has when a new press retargets it, and settles on a soft spring with a slight bounce.
 */
internal class NotflixVerticalGlider(private val state: LazyListState) {
    private val anim = Animatable(0f)
    private var lastVelocity = 0f
    private var lastFrameMs = 0L

    suspend fun glideBy(distance: Float, held: Boolean) {
        if (distance == 0f) return
        state.scroll {
            var applied = 0f
            anim.snapTo(0f)
            // Carry the speed of a glide that a new press just interrupted.
            val carry = if (SystemClock.uptimeMillis() - lastFrameMs < 120) lastVelocity else 0f
            anim.animateTo(distance, spec(held), initialVelocity = carry) {
                val step = value - applied
                applied += scrollBy(step)
                lastVelocity = this.velocity
                lastFrameMs = SystemClock.uptimeMillis()
            }
            lastVelocity = 0f
        }
    }

    private fun spec(held: Boolean): AnimationSpec<Float> {
        val stiffness = when (NotflixBrowseStyle.speed.value) {
            NotflixBrowseStyle.Speed.RELAXED -> 170f
            NotflixBrowseStyle.Speed.NORMAL -> 240f
            NotflixBrowseStyle.Speed.QUICK -> 380f
        }
        // A held key glides on without bouncing at every row; a single press lands with a small bounce.
        return if (held) spring(dampingRatio = 1f, stiffness = stiffness * 2.2f)
        else spring(dampingRatio = 0.74f, stiffness = stiffness)
    }
}
