package com.nuvio.tv.livetv.ui

import com.nuvio.tv.ui.components.NuvioTab
import com.nuvio.tv.ui.components.NuvioRoundButton
import com.nuvio.tv.ui.components.NuvioActionButton
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.mobile.MobileTouchDialog
import com.nuvio.tv.mobile.mobileTabSwipe
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenChosen
import com.nuvio.tv.ui.util.spokenHeading

/*
 * Live TV on an upright phone. A TV guide squeezed into a phone's width showed two or three letters of each show, so
 * a phone opens on a plain list instead: a channel a row, what's on now with its progress, and what's next. The
 * timeline is one tap away, and the groups are buttons along the top of both.
 */

/** A row of the list, tall enough for a thumb and three lines. */
internal val GUIDE_PHONE_ROW = 84.dp

/** The logo's side of a row: a press and hold there is the channel's own menu, on the rest the show's. */
internal val GUIDE_PHONE_LOGO = 96.dp

private const val PREFS = "mobile_live_tv"
private const val KEY_TIMELINE = "timeline"

/** Which way the phone shows the channels, remembered between visits. */
internal class GuidePhoneView(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var timeline by mutableStateOf(prefs.getBoolean(KEY_TIMELINE, false))
        private set

    fun show(timeline: Boolean) {
        this.timeline = timeline
        prefs.edit().putBoolean(KEY_TIMELINE, timeline).apply()
    }
}

@Composable
internal fun rememberGuidePhoneView(): GuidePhoneView {
    val context = LocalContext.current
    return remember { GuidePhoneView(context) }
}

/** The top of Live TV on a phone: list or timeline, search, recordings and the guide's settings, then the groups. */
@Composable
internal fun GuidePhoneTop(
    view: GuidePhoneView,
    groups: List<ChannelGroup>,
    selectedId: String?,
    onNow: () -> Unit,
    onGroup: (ChannelGroup) -> Unit,
    onGroupMenu: (ChannelGroup) -> Unit,
    onRecordings: () -> Unit,
    onGear: () -> Unit,
) {
    var allGroups by remember { mutableStateOf(false) }
    val search = groups.firstOrNull { it.id == ChannelGroup.SEARCH }
    val shown = remember(groups) { groups.filter { it.id != ChannelGroup.SEARCH } }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(NuvioTheme.spacing.sm), Alignment.CenterVertically) {
            ViewButton(stringResource(R.string.mobile_live_on_now), !view.timeline) { view.show(timeline = false); onNow() }
            ViewButton(stringResource(R.string.mobile_live_timeline), view.timeline) { view.show(timeline = true); onNow() }
            Spacer(Modifier.weight(1f))
            if (search != null) RoundButton(Icons.Default.Search, stringResource(R.string.iptv_gx_search)) { onGroup(search) }
            RoundButton(Icons.Default.FiberManualRecord, stringResource(R.string.iptv_recordings_recordings), onClick = onRecordings)
            RoundButton(Icons.Default.Settings, stringResource(R.string.nav_settings), onClick = onGear)
        }
        Spacer(Modifier.height(8.dp))
        val row = rememberLazyListState()
        LaunchedEffect(selectedId, shown.size) {
            val at = shown.indexOfFirst { it.id == selectedId }
            if (at >= 0) row.animateScrollToItem(at)
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "all_groups") {
                Box(
                    Modifier.size(width = 44.dp, height = 40.dp).clip(RoundedCornerShape(50)).background(guideSurface())
                        .clickable(role = Role.Button) { allGroups = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.mobile_live_all_groups), tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(20.dp))
                }
            }
            items(shown, key = { it.id }) { g -> GroupButton(g, g.id == selectedId, onClick = { onGroup(g) }, onHold = { onGroupMenu(g) }) }
        }
    }
    if (allGroups) AllGroups(
        shown, selectedId,
        onPick = { allGroups = false; onGroup(it) },
        onHold = { allGroups = false; onGroupMenu(it) },
        onDismiss = { allGroups = false }
    )
}

/** The groups a sideways swipe goes through: the buttons' order, past the locked ones (they ask for the PIN when tapped). */
internal fun swipeGroups(groups: List<ChannelGroup>): List<ChannelGroup> = groups.filter { it.id != ChannelGroup.SEARCH && !it.locked }

/** The phone's channel list: a swipe sideways goes to the group beside this one, as nuTube's tabs do. The timeline's swipe is the time. */
@Composable
internal fun Modifier.guidePhoneGroupSwipe(groups: List<ChannelGroup>, selectedId: String?, onGroup: (ChannelGroup) -> Unit): Modifier {
    val order = remember(groups) { swipeGroups(groups) }
    return mobileTabSwipe(order.indexOfFirst { it.id == selectedId }, order.size) { at -> order.getOrNull(at)?.let(onGroup) }
}

@Composable
private fun ViewButton(label: String, on: Boolean, onClick: () -> Unit) = NuvioTab(text = label, selected = on, onClick = onClick)

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) = NuvioRoundButton(icon, label, onClick)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupButton(group: ChannelGroup, on: Boolean, onClick: () -> Unit, onHold: () -> Unit) =
    NuvioActionButton(group.title, onClick, icon = if (group.locked) Icons.Default.Lock else null, selected = on, onLongClick = onHold)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AllGroups(groups: List<ChannelGroup>, selectedId: String?, onPick: (ChannelGroup) -> Unit, onHold: (ChannelGroup) -> Unit, onDismiss: () -> Unit) {
    MobileTouchDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().skinPanel(RoundedCornerShape(20.dp)).padding(vertical = 12.dp)) {
            LiveText(stringResource(R.string.mobile_live_all_groups), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading().padding(horizontal = 20.dp, vertical = 8.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
                items(groups, key = { it.id }) { g ->
                    val ink = if (g.id == selectedId) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextPrimary
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).spokenChosen(g.id == selectedId).combinedClickable(role = Role.Button, onClick = { onPick(g) }, onLongClick = { onHold(g) }).padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiveText(g.title, modifier = Modifier.weight(1f), color = ink)
                        if (g.locked) Icon(Icons.Default.Lock, null, tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(16.dp))
                        else LiveText(g.count.toString(), size = LiveType.Body, color = NuvioTheme.colors.TextSecondary)
                    }
                }
            }
        }
    }
}

/** A channel: its logo, its name, what's on now with how far it is, and what's next. Touch is the list's ([guidePhoneTouch]). */
@Composable
internal fun GuidePhoneRow(
    channel: LiveChannel,
    name: String,
    programs: List<EpgProgram>,
    now: Long,
    use24h: Boolean,
    playing: Boolean,
    favorite: Boolean,
    recording: Boolean,
) {
    val on = remember(programs, now) { programs.lastOrNull { it.startMs <= now && it.stopMs > now } }
    val next = remember(programs, now) { programs.filter { it.startMs > now }.minByOrNull { it.startMs } }
    Row(
        Modifier.fillMaxWidth().height(GUIDE_PHONE_ROW).padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (playing) NuvioTheme.colors.FocusBackground else guideSurface())
            .semantics(mergeDescendants = true) { role = Role.Button } // The list takes the finger's tap, and TalkBack's
            .spokenPlaying(playing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(GUIDE_PHONE_LOGO).fillMaxHeight().then(if (on != null) Modifier.spokenName(name) else Modifier), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChannelLogo(channel.logo, backup = channel.logoBackup, size = 44.dp)
                // With a show on, its title has the first line, so the channel's name goes here. The box already speaks it.
                if (on != null) LiveText(name, Modifier.padding(horizontal = 4.dp).clearAndSetSemantics { }, NuvioTheme.colors.TextSecondary, LiveType.Small, align = TextAlign.Center)
            }
        }
        Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(on?.title ?: name, size = LiveType.Title, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                if (recording) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.FiberManualRecord, stringResource(R.string.iptv_gt_recording), tint = NuvioTheme.colors.Error, modifier = Modifier.size(12.dp))
                }
                if (favorite) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Star, stringResource(R.string.iptv_calendar_pick_favorite), tint = NuvioTheme.colors.Rating, modifier = Modifier.size(14.dp))
                }
            }
            if (on != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressBar(((now - on.startMs).toFloat() / (on.stopMs - on.startMs).coerceAtLeast(1)).coerceIn(0f, 1f), Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    LiveText(formatClock(on.stopMs, use24h), size = LiveType.Small, color = NuvioTheme.colors.TextSecondary)
                }
            }
            LiveText(
                next?.let { stringResource(R.string.mobile_live_next, formatClock(it.startMs, use24h), it.title) } ?: if (on != null) "" else stringResource(R.string.iptv_guide_no_information),
                size = LiveType.Small, color = NuvioTheme.colors.TextSecondary
            )
        }
    }
}

/**
 * Phone only: a finger on the channel rows. [onTap] and [onHold] get the row under it, and the place across the row
 * past the first [side] (0 to 1), or null on the channel's own side.
 */
@Composable
internal fun Modifier.guidePhoneTouch(list: LazyListState, side: Dp, onTap: (Int, Float?) -> Unit, onHold: (Int, Float?) -> Unit): Modifier {
    if (!com.nuvio.tv.mobile.rememberIsPhoneDevice()) return this
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val channelSide by rememberUpdatedState(side)
    return pointerInput(list) {
        fun at(pos: Offset, act: (Int, Float?) -> Unit) {
            val hit = list.layoutInfo.visibleItemsInfo.firstOrNull { pos.y >= it.offset && pos.y < it.offset + it.size } ?: return
            val edge = channelSide.toPx()
            act(hit.index, if (pos.x < edge) null else ((pos.x - edge) / (size.width - edge).coerceAtLeast(1f)).coerceIn(0f, 1f))
        }
        detectTapGestures(onLongPress = { at(it, hold) }, onTap = { at(it, tap) })
    }
}
