package com.nuvio.tv.ui.util

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import com.nuvio.tv.R
import com.nuvio.tv.mobile.MobileMode
import com.nuvio.tv.mobile.MobileTouch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/*
 * What TalkBack says and can do, for things that aren't one of Compose's own controls. TV buttons, cards and tabs
 * already speak for themselves; reach for these only when something is drawn by hand.
 */

/** Marks a page or section title as a heading, so TalkBack can jump from one to the next. */
fun Modifier.spokenHeading(): Modifier = semantics { heading() }

/** A drawn button that only answers a finger (`mobileTap`): what TalkBack calls it, in place of what is drawn in it. */
fun Modifier.spokenButton(label: String, onPress: () -> Unit): Modifier = clearAndSetSemantics {
    contentDescription = label
    role = Role.Button
    onClick { onPress(); true }
}

/**
 * A dialog's dim background, or the panel on it, taking a finger's tap. `clickable` there made TalkBack read the
 * whole panel out as one button; this takes the same taps and focus without being something it stops on.
 */
fun Modifier.quietTap(onTap: () -> Unit = {}): Modifier = tapBehind(onTap).focusable()

/**
 * A tap on what lies behind a panel's buttons ([quietTap] without the focus). On a phone or tablet the TV button under
 * the finger comes first, for a tap and for a press and hold: it has no touch of its own, and this took it away.
 */
fun Modifier.tapBehind(onTap: () -> Unit = {}): Modifier = pointerInput(onTap) {
    val byTouch = MobileMode.phoneDevice
    detectTapGestures(
        onLongPress = if (byTouch) ({ MobileTouch.longPress() }) else null,
        onTap = { if (!byTouch || !MobileTouch.tap()) onTap() }
    )
}

/** The chosen one of a list, for a row or card that shows it only with a colour or a tick. The others say nothing extra. */
fun Modifier.spokenChosen(chosen: Boolean): Modifier = if (chosen) semantics { selected = true } else this

/** Offers what otherwise takes a press and hold, a drag or a key as named actions in TalkBack's menu. */
fun Modifier.spokenActions(vararg actions: Pair<String, () -> Unit>): Modifier =
    if (actions.isEmpty()) this else semantics {
        customActions = actions.map { (label, act) -> CustomAccessibilityAction(label) { act(); true } }
    }

/** What a press and hold does, as TalkBack's "More actions". Nothing without an [action]. */
@Composable
fun Modifier.spokenMore(action: (() -> Unit)?): Modifier =
    if (action == null) this else spokenActions(stringResource(R.string.cd_more_actions) to action)

/** A row picked up to be moved: said as moving, with Move Up and Move Down in TalkBack's menu ([onMove] gets -1 or 1). */
@Composable
fun Modifier.spokenMoving(moving: Boolean, onMove: (Int) -> Unit): Modifier {
    if (!moving) return this
    val state = stringResource(R.string.iptv_gx_a11y_moving)
    return semantics(mergeDescendants = true) { stateDescription = state }.spokenActions(
        stringResource(R.string.cd_move_up) to { onMove(-1) },
        stringResource(R.string.cd_move_down) to { onMove(1) }
    )
}

/**
 * A slider or fader for TalkBack: its value in words, and moving it one [step] at a time. Pass a [valueText] unless
 * a percentage is what the slider means.
 */
fun Modifier.spokenSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    valueText: String?,
    enabled: Boolean = true,
    onChange: (Float) -> Unit
): Modifier = semantics {
    val stops = if (step > 0f) ((range.endInclusive - range.start) / step).roundToInt() else 0
    progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range, (stops - 1).coerceAtLeast(0))
    if (valueText != null) stateDescription = valueText
    if (enabled) {
        setProgress { target ->
            onChange(spokenSliderTarget(value, target, step, range))
            true
        }
    } else {
        disabled()
    }
}

/** Where a slider goes when TalkBack asks for [target]: at least one whole [step] away, or a small nudge would round back. */
internal fun spokenSliderTarget(value: Float, target: Float, step: Float, range: ClosedFloatingPointRange<Float>): Float {
    val moved = target - value
    val to = if (moved != 0f && abs(moved) < step) value + step * sign(moved) else target
    return to.coerceIn(range)
}

/**
 * A playing position for a seek bar to speak: it holds still while the video plays, so TalkBack doesn't read the time
 * out every second, and moves at once on a seek (or after a minute).
 */
@Composable
fun rememberSpokenPosition(positionMs: Long): Long {
    val held = remember { longArrayOf(positionMs, positionMs) } // The last position seen, and the one spoken
    if (abs(positionMs - held[0]) > SEEK_JUMP_MS || abs(positionMs - held[1]) >= SPOKEN_EVERY_MS) held[1] = positionMs
    held[0] = positionMs
    return held[1]
}

private const val SEEK_JUMP_MS = 3_000L
private const val SPOKEN_EVERY_MS = 60_000L
