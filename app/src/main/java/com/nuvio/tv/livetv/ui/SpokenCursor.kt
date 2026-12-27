package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.nuvio.tv.R
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.screens.player.formatTime
import com.nuvio.tv.ui.util.rememberSpokenPosition
import com.nuvio.tv.ui.util.spokenActions
import com.nuvio.tv.ui.util.spokenSlider

/*
 * What TalkBack says in Live TV, Sports, On Demand, Music and nuTube, beside the shared ones in
 * ui/util/AccessibilitySemantics.kt.
 */

/**
 * For a list that keeps the remote to itself and only draws its highlight (the guide, overlay mode, the pickers):
 * [parts] say what is highlighted, and TalkBack reads them out as the highlight moves. Nothing on a phone, where each
 * row is touched for itself.
 */
@Composable
internal fun Modifier.spokenCursor(vararg parts: String?): Modifier = spokenCursor(parts.toList())

/** [spokenCursor] with its [parts] worked out elsewhere. */
@Composable
internal fun Modifier.spokenCursor(parts: List<String?>): Modifier {
    val text = parts.filter { !it.isNullOrBlank() }.joinToString(", ")
    if (text.isEmpty() || rememberIsPhoneDevice()) return this
    return semantics {
        contentDescription = text
        liveRegion = LiveRegionMode.Polite
    }
}

/** [spokenCursor] for the guide (no [name]: the highlight is elsewhere): the channel, the show under the highlight with its times, and how the channel is marked. */
@Composable
internal fun Modifier.spokenGuideCursor(
    name: String?,
    block: GuideBlock?,
    use24h: Boolean,
    hidden: Boolean?,
    picked: Boolean,
    moving: Boolean
): Modifier = if (name == null) this else spokenCursor(
    name,
    when {
        moving -> stringResource(R.string.iptv_gx_a11y_moving)
        picked -> stringResource(R.string.iptv_gx_a11y_picked)
        hidden != null -> stringResource(if (hidden) R.string.iptv_gx_a11y_hidden else R.string.iptv_gx_a11y_shown)
        else -> null
    },
    block?.let { b -> b.program?.let { titleMarks(it.title).title } ?: stringResource(R.string.iptv_gx_no_information) },
    block?.program?.let { formatRange(it.startMs, it.stopMs, use24h) }
)

/** A drawn on / off switch, or the row that holds one: says it is a switch, and on or off. Put it before `clickable`. */
internal fun Modifier.spokenSwitch(on: Boolean): Modifier = semantics {
    role = Role.Switch
    toggleableState = ToggleableState(on)
}

/** What a drawn sign (an arrow, a tick) or a logo is called. */
internal fun Modifier.spokenName(name: String): Modifier = semantics { contentDescription = name }

/** A heading or group that OK folds shut and open. */
@Composable
internal fun Modifier.spokenFold(open: Boolean): Modifier {
    val state = stringResource(if (open) R.string.iptv_multiview_open else R.string.iptv_multiview_folded)
    return semantics { stateDescription = state }
}

/** The channel, song or video that is on now, where only a colour or a small picture shows it. */
@Composable
internal fun Modifier.spokenPlaying(playing: Boolean): Modifier {
    if (!playing) return this
    val state = stringResource(R.string.iptv_mx_a11y_playing)
    return semantics { stateDescription = state }
}

/** A drawn tab or row whose taps come from `mobileTap`: read as one thing, with its press, and [onHold] in TalkBack's menu. */
@Composable
internal fun Modifier.spokenTap(role: Role, chosen: Boolean? = null, onHold: (() -> Unit)? = null, onTap: () -> Unit): Modifier {
    val more = stringResource(R.string.cd_more_actions)
    val base = semantics(mergeDescendants = true) {
        this.role = role
        if (chosen != null) selected = chosen
        this.onClick { onTap(); true }
    }
    return if (onHold == null) base else base.spokenActions(more to onHold)
}

/** A row that Left and Right change: Decrease and Increase in TalkBack's menu ([onStep] gets -1 or 1). */
@Composable
internal fun Modifier.spokenStep(onStep: ((Int) -> Unit)?): Modifier =
    if (onStep == null) this else spokenActions(
        stringResource(R.string.cd_decrease) to { onStep(-1) },
        stringResource(R.string.cd_increase) to { onStep(1) }
    )

/** A drawn seek bar: where it is ("1:20 of 4:05"), and TalkBack moves it ten seconds at a time. */
@Composable
internal fun Modifier.spokenSeekBar(positionMs: Long, durationMs: Long, onSeekTo: (Long) -> Unit): Modifier {
    val label = stringResource(R.string.cd_seek_bar)
    val value = stringResource(R.string.a11y_seek_position, formatTime(rememberSpokenPosition(positionMs)), formatTime(durationMs))
    return semantics { contentDescription = label }
        .spokenSlider(positionMs.toFloat(), 0f..durationMs.coerceAtLeast(1L).toFloat(), 10_000f, value) { onSeekTo(it.toLong()) }
}
