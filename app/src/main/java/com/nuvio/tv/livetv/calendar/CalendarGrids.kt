package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterCard(
    poster: String?,
    title: String,
    caption: String,
    corner: String?,
    bell: Boolean,
    tag: CalendarTag?,
    st: CalendarLiveStatus?,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            modifier
                .graphicsLayer { val s = if (focused) FOCUS_SCALE else 1f; scaleX = s; scaleY = s }
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(NuvioTheme.colors.BackgroundCard)
                .focusRing(focused, shape)
                .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick, onLongClick = onLongClick)
        ) {
            if (poster != null) coil3.compose.AsyncImage(model = poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else LiveText(title, size = 13.sp, weight = FontWeight.Bold, maxLines = 3, modifier = Modifier.align(Alignment.Center).padding(8.dp))
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                corner?.let { LiveTag(it, Color.Black.copy(alpha = 0.78f), Color.White) }
                Spacer(Modifier.weight(1f))
                if (bell) Box(Modifier.size(20.dp).clip(RoundedCornerShape(50)).background(NuvioTheme.colors.Secondary), contentAlignment = Alignment.Center) {
                    androidx.tv.material3.Icon(Icons.Default.Notifications, contentDescription = stringResource(R.string.iptv_cx_bell_on), tint = NuvioTheme.colors.OnSecondary, modifier = Modifier.size(12.dp))
                }
            }
            Column(Modifier.align(Alignment.BottomStart).padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (st != null && st != CalendarLiveStatus()) LiveBadges(st, compact = true)
                tag?.let { TagChip(it) }
            }
        }
        LiveText(title, size = 12.sp, weight = FontWeight.Bold, color = NuvioTheme.colors.TextPrimary, marquee = focused)
        LiveText(caption, size = 11.sp, color = NuvioTheme.colors.TextSecondary)
    }
}

@Composable
internal fun PosterGrid(
    entries: List<CalendarEntry>,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    isFollowed: (CalendarEntry) -> Boolean,
    status: (CalendarEntry) -> CalendarLiveStatus,
    onFocus: (CalendarEntry) -> Unit,
    onOpen: (CalendarEntry) -> Unit,
    onOptions: (CalendarEntry) -> Unit
) {
    val list = remember(entries) { entries.distinctBy { it.key } }
    val gridState = rememberLazyGridState()
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        gridState.scrollToItem(0); delay(80); runCatching { firstFocus.requestFocus() }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(if (com.nuvio.tv.mobile.rememberIsMobileView()) 3 else 7), // 3 posters across on a phone
        contentPadding = PaddingValues(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(40.dp, 12.dp), top = 6.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
            PosterCard(
                poster = e.poster,
                title = e.title,
                caption = listOfNotNull(e.episodeCode, e.guide?.channelName ?: e.network).joinToString(" · "),
                corner = cardTime(e, use24h),
                bell = e.followed || isFollowed(e),
                tag = e.tags.firstOrNull { it != CalendarTag.NEW },
                st = status(e),
                modifier = (if (i == 0) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus(e.key),
                onFocus = { onFocus(e) },
                onClick = { onOpen(e) },
                onLongClick = { onOptions(e) }
            )
        }
    }
}

@Composable
internal fun FollowingGrid(
    following: List<CalendarFollowing>,
    entries: List<CalendarEntry>,
    now: Long,
    use24h: Boolean,
    firstFocus: FocusRequester,
    reset: Int,
    seriesOn: (CalendarFollow) -> Boolean,
    /** The status of the show's episode up top (recording, reminder…); null when it has none. */
    statusOf: (CalendarFollow) -> CalendarLiveStatus?,
    onFocus: (CalendarFollow) -> Unit,
    onOpen: (CalendarFollowing) -> Unit,
    onOptions: (CalendarFollowing) -> Unit
) {
    val today = LocalDate.now()
    val gridState = rememberLazyGridState()
    LaunchedEffect(reset) {
        if (reset == 0) return@LaunchedEffect
        gridState.scrollToItem(0); delay(80); runCatching { firstFocus.requestFocus() }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(if (com.nuvio.tv.mobile.rememberIsMobileView()) 3 else 7), // 3 posters across on a phone
        contentPadding = PaddingValues(start = com.nuvio.tv.mobile.mobileDp(64.dp, 12.dp), end = com.nuvio.tv.mobile.mobileDp(40.dp, 12.dp), top = 6.dp, bottom = 60.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        itemsIndexed(following, key = { _, fw -> fw.follow.id }) { i, fw ->
            val f = fw.follow
            val next = entries.firstOrNull { (it.contentId == (f.imdbId ?: f.id) || it.contentId == f.id || it.key == f.id) && whenOf(it) > now }
            val gridContext = androidx.compose.ui.platform.LocalContext.current
            val caption = when {
                f.isAiring -> gridContext.getString(R.string.iptv_calendar_follow_on_at, f.channelName ?: gridContext.getString(R.string.iptv_calendar_tv), dayWord(java.time.Instant.ofEpochMilli(f.startMs).atZone(ZoneId.systemDefault()).toLocalDate(), today, gridContext), formatClock(f.startMs, use24h))
                next != null -> gridContext.getString(R.string.iptv_calendar_next, dayWord(next.day, today, gridContext)) + (next.episodeCode?.let { " · $it" } ?: "")
                f.type == "movie" -> gridContext.getString(R.string.iptv_calendar_waiting_to_come_out)
                else -> gridContext.getString(R.string.iptv_calendar_nothing_announced)
            }
            PosterCard(
                // A bell, or why it's followed for you ("WATCHING", "LIBRARY", "YOUR LISTS").
                poster = f.poster, title = f.name, caption = caption, corner = fw.why, bell = fw.bell, tag = null,
                st = (statusOf(f) ?: CalendarLiveStatus()).let { if (seriesOn(f)) it.copy(series = true) else it }.takeIf { it != CalendarLiveStatus() },
                modifier = (if (i == 0) Modifier.focusRequester(firstFocus).homeMark() else Modifier).cardFocus("follow|" + f.id),
                onFocus = { onFocus(f) }, onClick = { onOpen(fw) }, onLongClick = { onOptions(fw) }
            )
        }
    }
}

// -------------------------------------------------------------------- small parts
