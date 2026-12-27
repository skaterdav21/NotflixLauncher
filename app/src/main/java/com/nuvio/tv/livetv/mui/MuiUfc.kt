package com.nuvio.tv.livetv.mui

import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.livetv.sports.toggleReminder
import com.nuvio.tv.livetv.sports.closeGame
import com.nuvio.tv.livetv.sports.openGame
import com.nuvio.tv.livetv.calendar.keepFocusIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import com.nuvio.tv.ui.util.datePattern
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.sports.ChannelMatch
import com.nuvio.tv.livetv.sports.EventArt
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.SportsPosters
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.ui.formatClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The league the UFC page is about (ESPN's "mma/ufc"). */
internal const val UFC_LEAGUE_ID = "mma/ufc"

/** Short name for a poster tile: "UFC 325: Volkanovski vs. Lopes 2" -> "UFC 325". */
private fun sameDay(a: Long, b: Long): Boolean {
    val x = java.util.Calendar.getInstance().apply { timeInMillis = a }
    val y = java.util.Calendar.getInstance().apply { timeInMillis = b }
    return x.get(java.util.Calendar.YEAR) == y.get(java.util.Calendar.YEAR) && x.get(java.util.Calendar.DAY_OF_YEAR) == y.get(java.util.Calendar.DAY_OF_YEAR)
}

private fun shortName(title: String): String = title.substringBefore(":").trim().ifEmpty { title }

private fun hasRealTime(ev: SportsEvent): Boolean {
    if (!ev.hasTime) return false
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ev.startMs }
    return !(c.get(java.util.Calendar.HOUR_OF_DAY) == 0 && c.get(java.util.Calendar.MINUTE) == 0)
}

/** TheSportsDB's pictures for each of [list] (looked up one after the other, cached by SportsPosters, shown as they arrive). */
@Composable
private fun rememberArts(list: List<SportsEvent>): Map<String, EventArt> {
    val ctx = LocalContext.current
    val league = remember { SportsCatalog.league(UFC_LEAGUE_ID) }
    val key = list.joinToString(",") { it.id }
    val arts by produceState(emptyMap<String, EventArt>(), key) {
        // What is cached shows at once; the rest is looked up three at a time (the list is already nearest-first), so a
        // page of fourteen events no longer waits for them one after the other.
        var got = HashMap<String, EventArt>()
        val wanted = list.filter { SportsPosters.wants(it, league) }
        for (ev in wanted) SportsPosters.peek(ev)?.let { got[ev.id] = it }
        if (got.isNotEmpty()) value = HashMap(got)
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            for (ev in wanted) {
                if (got.containsKey(ev.id)) continue
                launch {
                    gate.withPermit {
                        val art = SportsPosters.artFor(ctx, ev, league)
                        if (art != null) synchronized(got) { got[ev.id] = art; value = HashMap(got) }
                    }
                }
            }
        }
    }
    return arts
}

/**
 * The UFC page of the design: the next event as a hero (poster, name, when, Watch), trailers and highlights, and a
 * row of event posters. Every event opens its own page. Events come from the same sports feed as the rest of Sports;
 * the pictures and trailer links from TheSportsDB (no key = nothing to show, never a made-up entry).
 */
@Composable
internal fun MuiUfcPage(
    vm: SportsViewModel,
    events: List<SportsEvent>,
    now: Long,
    use24h: Boolean,
    onOpen: (SportsEvent) -> Unit,
    onWatch: (SportsEvent, ChannelMatch) -> Unit,
    onPlayClip: (com.nuvio.tv.livetv.sports.SportsHighlights.Clip) -> Unit = {},
) {
    val noVideo = stringResource(R.string.mui_no_video_event)
    val matches by vm.matches.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ufc = remember(events) { events.filter { it.leagueId == UFC_LEAGUE_ID }.distinctBy { it.id } }
    val upcoming = remember(ufc, now / 600_000L) { ufc.filter { it.state != GameState.POST }.sortedBy { it.startMs } }
    val past = remember(ufc) { ufc.filter { it.state == GameState.POST }.sortedByDescending { it.startMs } }
    val shown = remember(upcoming, past) { (upcoming + past).take(14) }
    val arts = rememberArts(shown)
    val ctx = LocalContext.current
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()) }
    val next = upcoming.firstOrNull()
    // A trailer per upcoming event (past ones: highlights). Its video is TheSportsDB's own when it has one, else the matching
    // upload of the official UFC channel (its public feed, matched by card number or the two main-event surnames). It always
    // plays in the Nuvio player. With no video at all the card stays, as the UFC gradient, and says so when it is picked.
    val trailers = remember(shown) { shown.take(8) }
    val league = remember { SportsCatalog.league(UFC_LEAGUE_ID) }
    val base = officialLeagueColor(league)

    if (ufc.isEmpty()) {
        MuiText(stringResource(R.string.mui_no_ufc_events), size = 18, color = Mui.Dim, modifier = Modifier.padding(top = 24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(top = 6.dp, bottom = 60.dp)) {
        if (next != null) item(key = "hero") {
            val art = arts[next.id]
            val watchable = matches[next.id].orEmpty().sortedByDescending { it.score }.firstOrNull()
            val backdrop = art?.backdrop ?: art?.poster
            var backOk by remember(backdrop) { androidx.compose.runtime.mutableStateOf(true) }
            // The hero at the top of the page: the event's wide picture behind, its poster, name, date and Watch.
            // The focus box wraps the clipped box (not the other way round): the ring is drawn outside the hero, and
            // a clip on the outside would cut it off, so a focused hero showed no ring at all.
            MuiFocusBox(Modifier.fillMaxWidth().padding(end = if (rememberIsMobileView()) UPRIGHT_EDGE else 48.dp).height(236.dp), shape = RoundedCornerShape(24.dp), scale = 1f, card = true, onClick = { onOpen(next) }) { _ -> // theme-check: ok: the page's full-width picture
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(Brush.horizontalGradient(listOf(deepen(base), Mui.Card))),
                ) {
                    if (backdrop != null && backOk) {
                        AsyncImage(model = artRequest(backdrop, 1280, 480), contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize(), onError = { backOk = false })
                    }
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xE60D0D0D), Color(0x990D0D0D), Color(0x1A0D0D0D)))))
                    Row(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        UfcPoster(art, next, Modifier.fillMaxHeight().aspectRatio(2f / 3f))
                        Spacer(Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            val whenText = com.nuvio.tv.livetv.sports.dayWord(ctx, next.startMs, now).uppercase() + (if (hasRealTime(next)) " " + formatClock(next.startMs, use24h) else "")
                            MuiText(stringResource(R.string.live_next_event, whenText), size = 15, weight = FontWeight.Bold, color = Color(0xFFE6E8EC))
                            MuiText(next.title, size = if (rememberIsMobileView()) 24 else 36, strong = true, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                            val sub = listOfNotNull(next.subtitle, next.note).filter { it.isNotBlank() }.joinToString(" · ")
                            if (sub.isNotEmpty()) MuiText(sub, size = 17, color = Color(0xFFE6E8EC), maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                            Spacer(Modifier.height(14.dp))
                            MuiPill(stringResource(R.string.iptv_rec_watch), false, vector = Icons.Filled.PlayArrow, onClick = {
                                if (watchable != null) onWatch(next, watchable) else onOpen(next)
                            })
                        }
                    }
                }
            }
        }
        item(key = "ufc-highlights") { HighlightsRow(league, onPlay = onPlayClip) }
        if (trailers.isNotEmpty()) {
            item(key = "trailers-title") { MuiText(stringResource(R.string.mui_trailers_highlights), size = 24, strong = true) }
            item(key = "trailers") {
                MuiRowScroll {
                val rowState = rememberLazyListState()
                LazyRow(Modifier.glowRoom().rowEdgeFade(rowState, GLOW_ROOM).muiRememberFocus().keepFocusIn(right = true), state = rowState, horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = ROW_END) {
                    items(trailers, key = { it.id }) { ev ->
                        val art = arts[ev.id]
                        val image = art?.thumb ?: art?.fanart ?: art?.banner ?: art?.poster
                        Column(Modifier.width(CARD_W)) {
                            MuiFocusBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = com.nuvio.tv.ui.components.pageCardShape(16.dp), scale = 1f, card = true, onClick = {
                                scope.launch {
                                    val own = art?.video?.takeIf { it.isNotBlank() }
                                    val clip = if (own != null) {
                                        com.nuvio.tv.livetv.sports.SportsHighlights.Clip("tsdb:${ev.id}", shortName(ev.title), com.nuvio.tv.livetv.sports.SportsHighlights.kindOf(shortName(ev.title) + if (ev.state == GameState.POST) " highlights" else " trailer"), null, null, own, "UFC", ev.startMs)
                                    } else league?.let { runCatching { com.nuvio.tv.livetv.sports.SportsHighlights.forEvent(it, ev) }.getOrNull() }
                                    if (clip != null) onPlayClip(clip) else LiveTvNotice.show(noVideo)
                                }
                            }) { _ ->
                                Box(Modifier.fillMaxSize().skinCard(com.nuvio.tv.ui.components.pageCardShape(16.dp), Mui.Raised)) {
                                    if (image != null) AsyncImage(model = artRequest(image, 440, 248), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    else Box(Modifier.fillMaxSize().angleGradient(listOf(vivid(base), cardMiddle(vivid(base), vivid(companion(base))), vivid(companion(base))), 135f, listOf(0f, 0.5f, 1f)), contentAlignment = Alignment.Center) {
                                        MuiText(shortName(ev.title), size = 20, weight = FontWeight.Black, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
                                    }
                                    Box(
                                        Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000)).padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) { MuiText("UFC", size = 12, weight = FontWeight.Black) }  // theme-check: ok: a brand
                                    Box(Modifier.align(Alignment.Center).size(42.dp).clip(CircleShape).background(Color(0x990D0D0D)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(24.dp))
                                    }
                                }
                            }
                            MuiText(shortName(ev.title) + " · " + (if (ev.state == GameState.POST) stringResource(R.string.msp_highlights) else stringResource(R.string.live_official_trailer)), size = 16, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
                }
            }
        }
        item(key = "events-title") { MuiText(stringResource(R.string.iptv_sports_events), size = 24, strong = true) }
        item(key = "events") {
            MuiRowScroll {
            val rowState = rememberLazyListState()
            LazyRow(Modifier.glowRoom().rowEdgeFade(rowState, GLOW_ROOM).muiRememberFocus().keepFocusIn(right = true), state = rowState, horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = ROW_END) {
                items(shown, key = { it.id }) { ev ->
                    // Today's event, or else the next one within a week, stands out (accent frame and a TODAY / NEXT tag);
                    // events that are over say Replay, so they are never mistaken for what is coming.
                    val featured = next != null && ev.id == next.id && (sameDay(ev.startMs, now) || ev.startMs - now < 7 * 24 * 3_600_000L)
                    val over = ev.state == GameState.POST
                    Column(Modifier.width(if (featured) 132.dp else 112.dp)) {
                        MuiFocusBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f), shape = com.nuvio.tv.ui.components.pageCardShape(14.dp), scale = 1f, card = true, onClick = { onOpen(ev) }) { _ ->
                            Box(Modifier.fillMaxSize()) {
                                UfcPoster(arts[ev.id], ev, Modifier.fillMaxSize().alpha(if (over) 0.78f else 1f))
                                if (featured) Box(Modifier.fillMaxSize().border(3.dp, Mui.accent, com.nuvio.tv.ui.components.pageCardShape(14.dp)))
                                val tag = when { featured && sameDay(ev.startMs, now) -> "TODAY"; featured -> "NEXT"; over -> "REPLAY"; else -> null }
                                if (tag != null) Box(Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(if (featured) Mui.accent else Color(0xB3000000)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                    MuiText(tag, size = 11, weight = FontWeight.Black)
                                }
                            }
                        }
                        MuiText(shortName(ev.title), size = 16, strong = featured, maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                        MuiText(dateFmt.format(Date(ev.startMs)), size = 13, color = Mui.Dim, maxLines = 1)
                    }
                }
            }
            }
        }
    }
}

/** An event's poster (or, until it is known, a drawn tile in the UFC colour with the event's name). */
@Composable
private fun UfcPoster(art: EventArt?, ev: SportsEvent, modifier: Modifier) {
    val url = art?.poster ?: art?.thumb ?: art?.fanart
    var failed by remember(url) { androidx.compose.runtime.mutableStateOf(false) }
    Box(modifier.skinCard(com.nuvio.tv.ui.components.pageCardShape(14.dp), Mui.Raised)) {
        if (url != null && !failed) {
            AsyncImage(model = artRequest(url, 320, 480), contentDescription = ev.title, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(), onError = { failed = true })
        } else {
            val base = officialLeagueColor(SportsCatalog.league(UFC_LEAGUE_ID))
            Box(Modifier.fillMaxSize().angleGradient(listOf(vivid(base), cardMiddle(vivid(base), vivid(companion(base))), vivid(companion(base))), 135f, listOf(0f, 0.5f, 1f)), contentAlignment = Alignment.Center) {
                // No poster: the two main-event fighters' portraits (ESPN) over the UFC gradient. Without both, the typographic gradient.
                val heads by androidx.compose.runtime.produceState<com.nuvio.tv.livetv.sports.SportsUfcHeadshots.Pair2?>(null, ev.id) {
                    value = runCatching { com.nuvio.tv.livetv.sports.SportsUfcHeadshots.of(ev) }.getOrNull()
                }
                val h = heads
                if (h != null) {
                    Row(Modifier.fillMaxSize()) {
                        AsyncImage(model = artRequest(h.left, 320, 480), contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.weight(1f).fillMaxHeight())
                        AsyncImage(model = artRequest(h.right, 320, 480), contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xCC000000)))))
                }
                MuiText(shortName(ev.title), size = 17, weight = FontWeight.Black, align = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 3, modifier = Modifier.padding(8.dp).align(if (h != null) Alignment.BottomCenter else Alignment.Center))
            }
        }
    }
}

/** An image request limited to the size it is shown at: a full-size poster is never decoded on a low-memory TV. */
@Composable
private fun artRequest(url: String, w: Int, h: Int): coil3.request.ImageRequest {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return remember(url, w, h) { coil3.request.ImageRequest.Builder(ctx).data(com.nuvio.tv.livetv.sports.SportsImages.secure(url)).size(w, h).build() }
}

/**
 * The page of one UFC event: the poster, the date, the name, a few lines about it, Watch and Remind me, and where to
 * watch it on your own channels (or, once it is over, its replays and highlights).
 */
@Composable
internal fun MuiUfcEventPage(
    vm: SportsViewModel,
    ev: SportsEvent,
    use24h: Boolean,
    onBack: () -> Unit,
    onWatch: (ChannelMatch) -> Unit,
    onWatchHighlight: (ChannelMatch) -> Unit,
) {
    val noneShow = stringResource(R.string.mui_none_of_channels)
    BackHandler(onBack = onBack)
    com.nuvio.tv.mobile.MobileInnerPage()
    val matches by vm.matches.collectAsStateWithLifecycle()
    val vod by vm.repo.vodMatches.collectAsStateWithLifecycle()
    val vids by vm.repo.videoMatches.collectAsStateWithLifecycle()
    val follows by vm.follows.collectAsStateWithLifecycle()
    DisposableEffect(ev.id) {
        vm.repo.openGame(ev)
        onDispose { vm.repo.closeGame(ev.id) }
    }
    val league = remember { SportsCatalog.league(UFC_LEAGUE_ID) }
    val art = rememberArts(listOf(ev))[ev.id]
    val channels = matches[ev.id].orEmpty().sortedByDescending { it.score }
    val replays = vod[ev.id].orEmpty() + vids[ev.id].orEmpty()
    val reminded = follows.reminders.any { it.eventId == ev.id }
    val dateFmt = remember { SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(ev.id) { runCatching { first.requestFocus() } }
    val about = ev.about?.takeIf { it.isNotBlank() }
        ?: listOfNotNull(ev.subtitle, ev.note).filter { it.isNotBlank() }.joinToString(" · ").ifEmpty { league?.name ?: "UFC" }

    val upright = rememberIsMobileView()
    Row(Modifier.fillMaxSize().padding(end = if (upright) UPRIGHT_EDGE else 48.dp), horizontalArrangement = Arrangement.spacedBy(if (upright) 14.dp else 28.dp)) {
        Box(Modifier.width(if (upright) 110.dp else 210.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(18.dp))) {
            UfcPoster(art, ev, Modifier.fillMaxSize())
        }
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.skinCard(RoundedCornerShape(50), Mui.Raised).padding(horizontal = 12.dp, vertical = 4.dp)) {
                            MuiText(dateFmt.format(Date(ev.startMs)) + (if (hasRealTime(ev)) " · " + formatClock(ev.startMs, use24h) else ""), size = 15, weight = FontWeight.SemiBold, color = Mui.Dim)
                        }
                    }
                    MuiText(ev.title, size = 34, strong = true, maxLines = 2, modifier = Modifier.padding(top = 10.dp))
                    MuiText(about, size = 17, color = Mui.Dim, maxLines = 4, modifier = Modifier.padding(top = 6.dp))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val best = channels.firstOrNull()
                    if (ev.state != GameState.POST) {
                        MuiPill(stringResource(R.string.iptv_rec_watch), false, requester = first, vector = Icons.Filled.Tv, onClick = {
                            if (best != null) onWatch(best) else LiveTvNotice.show(noneShow)
                        })
                    }
                    if (ev.state == GameState.PRE) {
                        MuiPill(
                            if (reminded) stringResource(R.string.mui7_reminder_on) else stringResource(R.string.mui_remind_me), reminded, off = Mui.Raised,
                            vector = if (reminded) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                            onClick = { vm.repo.toggleReminder(ev) },
                        )
                    }
                }
            }
            if (ev.state != GameState.POST) {
                item { MuiText(stringResource(R.string.mui_where_to_watch), size = 22, strong = true, modifier = Modifier.padding(top = 8.dp)) }
                if (channels.isEmpty()) item { MuiText(stringResource(R.string.mui_none_of_channels), size = 17, color = Mui.Dim) }
                items(channels.take(12)) { m ->
                    ChannelPlayRow(m, null, Mui.Dim, null) { onWatch(m) }
                }
            } else {
                item { MuiText(stringResource(R.string.mui_replays_and_highlights), size = 22, strong = true, modifier = Modifier.padding(top = 8.dp)) }
                if (replays.isEmpty()) item { MuiText(stringResource(R.string.mui_looking_for_videos), size = 17, color = Mui.Dim) }
                items(replays.take(14)) { m ->
                    ChannelPlayRow(m, null, Mui.Dim, null) { onWatchHighlight(m) }
                }
            }
        }
    }
}
