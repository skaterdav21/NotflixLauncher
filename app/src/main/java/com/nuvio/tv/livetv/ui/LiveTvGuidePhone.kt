package com.nuvio.tv.livetv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Phone only: a finger dragged sideways over the guide moves it through the day, half a screen a swipe (Left and
 * Right on a TV). It stops at the oldest shows kept and at the last day loaded. [onMove] gets the new start time.
 */
@Composable
internal fun Modifier.guidePhoneSwipe(windowStart: Long, now: Long, settings: LiveTvSettings, onMove: (Long) -> Unit): Modifier {
    if (!rememberIsPhoneDevice()) return this
    val start by rememberUpdatedState(windowStart)
    val clock by rememberUpdatedState(now)
    val shown by rememberUpdatedState(settings)
    val move by rememberUpdatedState(onMove)
    return pointerInput(Unit) {
        var pulled = 0f
        detectHorizontalDragGestures(
            onDragStart = { pulled = 0f },
            onDragCancel = { pulled = 0f },
            onDragEnd = {
                val slot = GUIDE_SLOT_MS
                val step = (guideWindowMs(shown) / 2 / slot).coerceAtLeast(1) * slot
                val today = clock - Math.floorMod(clock, slot)
                val oldest = today - shown.epgPastHours * 60L * 60 * 1000
                val latest = today + shown.epgFutureDays * 24L * 60 * 60 * 1000
                val target = when {
                    pulled <= -48.dp.toPx() -> start + step
                    pulled >= 48.dp.toPx() -> start - step
                    else -> start
                }.coerceIn(minOf(oldest, start), maxOf(latest, start))
                if (target != start) move(target)
            }
        ) { change, delta -> change.consume(); pulled += delta }
    }
}

/** Half an hour, the guide's time step. */
private const val GUIDE_SLOT_MS = 30L * 60 * 1000

/**
 * Phone only: the guide opens on the channels with the group list put away (beside the grid it
 * left the shows a quarter of the width). This button, where the day sits above the channels,
 * brings the list back; picking a group puts it away again. A TV is unchanged: there Left and
 * Back open the list.
 */
@Composable
internal fun GuidePhoneGroupsButton(dayLabel: String, scale: Float, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.iptv_guide_phone_groups)
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(guideSurface())
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.AutoMirrored.Filled.List,
            contentDescription = label,
            tint = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.size((16f * scale).dp)
        )
        Spacer(Modifier.width(4.dp))
        LiveText(dayLabel, color = NuvioTheme.colors.TextPrimary, size = (13f * scale).sp, weight = FontWeight.Bold, maxLines = 1)
    }
}
