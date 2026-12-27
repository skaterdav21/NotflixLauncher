@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.components.nuvioTileLook
import android.content.Context
import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.theme.NuvioColors

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.spokenHeading

/*
 * Pieces of the game page: the row of the day's other games across the top, the tabs, and what
 * each channel's guide says (shown on the "Watch on" list and in Live TV's backup list).
 */

// ------------------------------------------------------------------ what the guide says

/** How sure we are, from the guide, that tuning in now shows the game. */
internal enum class GuideKind { NOW, LATER, OTHER, UNKNOWN, ENDED }

/** One channel's guide line: a short [text] with its colour ([kind]) and, sometimes, what's on now ([detail]). */
internal class GuideLine(val kind: GuideKind, val text: String, val detail: String?)

/** The colour for a [GuideKind]: green showing it, the accent later, amber something else on, grey unknown. */
internal fun guideColor(kind: GuideKind, accent: Color): Color = when (kind) {
    GuideKind.NOW -> SportsLook.Good
    GuideKind.LATER -> accent
    GuideKind.OTHER -> NuvioColors.Warning
    GuideKind.UNKNOWN, GuideKind.ENDED -> SportsLook.Dim
}

/**
 * What [m]'s channel guide says about the game: on now, on later (and what's on until then),
 * something else on while the game is live, or no listing. [onNow]: the channel's programme on
 * now, from the guide (null: nothing listed). [m]'s own programme is the listing the game was
 * matched to, when there is one.
 */
internal fun guideLine(context: Context, ev: SportsEvent, m: ChannelMatch, onNow: EpgProgram?, now: Long, use24h: Boolean): GuideLine {
    val p = m.program
    val nowTitle = onNow?.title?.takeIf { it.isNotBlank() }
    fun differs(a: EpgProgram?, b: EpgProgram?) = a == null || b == null || a.startMs != b.startMs || a.title != b.title
    return when {
        p != null && now >= p.startMs && now < p.stopMs -> GuideLine(GuideKind.NOW, sportsText(R.string.sportsui_showing_now), p.title.takeIf { it.isNotBlank() })
        p != null && p.startMs > now -> {
            val at = formatClock(p.startMs, use24h)
            val onNowTitle = nowTitle?.takeIf { differs(onNow, p) }
            // The game has started but this channel's listing is later: something else is on now.
            if (ev.state == GameState.LIVE && onNowTitle != null) GuideLine(GuideKind.OTHER, sportsText(R.string.sportsui_something_else_now), sportsText(R.string.sportsui_on_now_listed_at, onNowTitle, at))
            else GuideLine(GuideKind.LATER, sportsText(R.string.sportsui_shows_it_at, at), onNowTitle?.let { sportsText(R.string.sportsui_on_now_title, it) })
        }
        p != null -> GuideLine(GuideKind.ENDED, sportsText(R.string.sportsui_listing_ended), nowTitle?.let { sportsText(R.string.sportsui_on_now_title, it) })
        nowTitle != null -> GuideLine(
            if (ev.state == GameState.LIVE) GuideKind.OTHER else GuideKind.UNKNOWN,
            sportsText(R.string.sportsui_not_in_guide), sportsText(R.string.sportsui_on_now_title, nowTitle)
        )
        else -> GuideLine(GuideKind.UNKNOWN, sportsText(R.string.sportsui_no_guide_info), null)
    }
}

/** A coloured dot and the guide's words, on one line. */
@Composable
internal fun GuideLineText(
    line: GuideLine,
    size: androidx.compose.ui.unit.TextUnit = SportsType.Tiny,
    modifier: Modifier = Modifier,
    /** The words in another colour (the dot keeps the guide's colour). */
    textColor: Color? = null,
) {
    val color = guideColor(line.kind, NuvioTheme.colors.Secondary)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        LiveText(line.text, color = textColor ?: color, size = size, weight = FontWeight.Bold, maxLines = 1)
    }
}

// ------------------------------------------------------------------ the day's other games

/**
 * The day's other games in the same league (or the same sport, when the league has only this
 * one), for the row across the top of a game page. The open game is in it too.
 */
internal fun stripGames(ev: SportsEvent, known: List<SportsEvent>, dayStart: Long, dayEnd: Long): List<SportsEvent> {
    fun onDay(e: SportsEvent) = (e.startMs in dayStart until dayEnd) || (e.id == ev.id)
    val league = known.filter { it.leagueId == ev.leagueId && onDay(it) }
    val list = if (league.size >= 2) league else {
        val sport = SportsCatalog.league(ev.leagueId)?.sport
        known.filter { sport != null && SportsCatalog.league(it.leagueId)?.sport == sport && onDay(it) }
    }
    return list.distinctBy { it.id }.sortedWith(compareBy<SportsEvent> { it.startMs }.thenBy { it.id }).take(30)
}

/** The row of games across the top of a game page: the open one outlined, OK on another opens it. */
@Composable
internal fun GamesStrip(
    games: List<SportsEvent>,
    openId: String,
    hideScores: Boolean,
    use24h: Boolean,
    modifier: Modifier = Modifier,
    /** The open game's card, so the highlight can be put back on it after switching games here. */
    openReq: FocusRequester,
    onOpen: (SportsEvent) -> Unit
) {
    val state = rememberLazyListState()
    val at = games.indexOfFirst { it.id == openId }
    LaunchedEffect(openId, games.size) { if (at > 1) runCatching { state.scrollToItem(at - 1) } }
    LazyRow(
        modifier.fillMaxWidth().rowEdgeFade(state).focusRestorer { openReq }.keepFocusWhileHeld(vertical = false),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp)
    ) {
        itemsIndexed(games, key = { _, g -> g.id }) { _, g ->
            StripCard(g, g.id == openId, hideScores, use24h, if (g.id == openId) Modifier.focusRequester(openReq) else Modifier) { if (g.id != openId) onOpen(g) }
        }
    }
}

@Composable
private fun StripCard(ev: SportsEvent, open: Boolean, hideScores: Boolean, use24h: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val accent = NuvioTheme.colors.Secondary
    val league = SportsCatalog.league(ev.leagueId)
    val sport = league?.sport ?: Sport.OTHER
    val sides = ev.ordered(sport)
    val shape = RoundedCornerShape(10.dp)
    val showScore = ev.hasScore && !hideScores && ev.state != GameState.PRE
    Column(
        modifier
            .width(164.dp)
            .height(50.dp)
            .nuvioTileLook( // theme-check: ok: a small score button
                focused, shape, if (open) accent.copy(alpha = 0.16f) else SportsLook.Card,
                if (open) androidx.compose.foundation.BorderStroke(1.5.dp, accent) else androidx.compose.foundation.BorderStroke(1.dp, SportsLook.Border)
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveText(league?.name ?: "", color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val live = ev.state == GameState.LIVE
            val status = cornerStatus(context, ev, use24h, hideScores)
            LiveText(
                if (live) "● $status" else status,
                color = if (live) SportsLook.Live else SportsLook.Soft, size = SportsType.Tiny, weight = FontWeight.Black
            )
        }
        if (sides.size == 2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamLogo(sides[0].team, 15.dp)
                Spacer(Modifier.width(4.dp))
                LiveText(teamShort(sides[0].team), color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.ExtraBold)
                if (showScore) LiveText(" ${sides[0].score.orEmpty()}–${sides[1].score.orEmpty()} ", color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.Black)
                else LiveText("  v  ", color = SportsLook.Dim, size = SportsType.Tiny)
                LiveText(teamShort(sides[1].team), color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.ExtraBold)
                Spacer(Modifier.width(4.dp))
                TeamLogo(sides[1].team, 15.dp)
            }
        } else {
            LiveText(eventLook(ev, league).headline, color = NuvioColors.TextPrimary, size = SportsType.Small, weight = FontWeight.ExtraBold)
        }
    }
}

/** A team's short label for small spaces: its abbreviation (MCI), else its name. */
private fun teamShort(t: TeamInfo): String = t.abbr.takeIf { it.isNotBlank() && it.length <= 5 } ?: t.name

// ------------------------------------------------------------------ tabs

/** A tab on the game page (Overview, Stats, Line-ups, Table, Head to Head…): Nuvio's tab, ui/components/NuvioTabs.kt. */
@Composable
internal fun GameTabButton(text: String, selected: Boolean, modifier: Modifier = Modifier, onSelect: () -> Unit, onClick: () -> Unit) {
    com.nuvio.tv.ui.components.NuvioTab(
        text = text,
        selected = selected,
        onClick = onClick,
        // Moving onto a tab shows it (no OK needed); OK does the tab's own thing (Table: the whole table).
        modifier = modifier.onFocusChanged { if (it.isFocused) onSelect() }
    )
}

// ------------------------------------------------------------------ choose a channel (while watching)

/**
 * Another game picked in the player's Games list: its channels, best first, each with what its
 * guide says, a Watch button and a Multiview button (this channel and that one side by side).
 */
@Composable
internal fun GameChannelsDialog(
    game: SportsWatchGame,
    now: Long,
    use24h: Boolean,
    onNow: (String) -> EpgProgram?,
    onWatch: (ChannelMatch) -> Unit,
    onMultiview: (ChannelMatch) -> Unit,
    onDismiss: () -> Unit,
    /** Headings and their order (Channel Order); null: one list as before. */
    settings: com.nuvio.tv.livetv.model.LiveTvSettings? = null,
    playlistNames: Map<String, String> = emptyMap(),
    visibleChannels: @Composable (List<com.nuvio.tv.livetv.model.LiveChannel>, Int) -> Unit = { _, _ -> }
) {
    val ev = game.event
    val league = SportsCatalog.league(ev.leagueId)
    val context = androidx.compose.ui.platform.LocalContext.current
    val sides = ev.ordered(league?.sport ?: Sport.OTHER)
    val first = remember { FocusRequester() }
    // One row per channel: its other copies (HD, SD) folded in, as on the game page.
    val grouped = remember(game) { SportsMatcher.groupCopies(game.channels.filter { it.channel.sourceId != SportsVideos.SOURCE_ID }, null) }
    // Under the headings chosen in Channel Order (playlist / add-on, quality or none).
    val other = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_quality_other)
    val sections = remember(grouped, settings?.backupGroupBy, settings?.backupSourceOrder, settings?.backupQualityOrder, playlistNames, other) {
        if (settings == null) emptyList()
        else {
            val byKey = grouped.associateBy { it[0].channel.key }
            com.nuvio.tv.livetv.model.BackupOrder.organize(grouped.map { it[0].channel }, settings, playlistNames) { q ->
                com.nuvio.tv.ui.screens.settings.livetvQualityHeading(q, other)
            }.map { sec -> sec to sec.channels.mapNotNull { byKey[it.key] } }
        }
    }
    val headed = sections.size > 1 && sections.all { it.first.title.isNotBlank() }
    val rows = remember(grouped, sections) { if (sections.isEmpty()) grouped else sections.flatMap { it.second } }
    val headingAt = remember(sections) {
        var i = 0
        sections.associate { (sec, list) -> (i to sec).also { i += list.size } }
    }
    SportsDialog(onDismiss = onDismiss, width = 600.dp) {
        LiveText(
            if (sides.size == 2) sides.joinToString(" v ") { it.team.name } else ev.title,
            size = SportsType.Large, weight = FontWeight.Bold
        )
        LiveText(
            listOfNotNull(league?.name, cornerStatus(context, ev, use24h, hideScores = true), androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_sports_choose_channel)).joinToString("  ·  "),
            color = SportsLook.Dim, size = 12.sp
        )
        Spacer(Modifier.height(10.dp))
        if (rows.isEmpty()) {
            LiveText(sportsText(R.string.sportsui_none_show_game), color = SportsLook.Dim, size = SportsType.Body)
            return@SportsDialog
        }
        val guideList = androidx.compose.foundation.lazy.rememberLazyListState()
        val guideBlock = remember(guideList) { androidx.compose.runtime.derivedStateOf { guideList.firstVisibleItemIndex / 8 } }
        visibleChannels(remember(rows) { rows.map { it.first().channel } }, guideBlock.value * 8)
        androidx.compose.foundation.lazy.LazyColumn(
            Modifier.heightIn(max = 360.dp).keepFocusWhileHeld(horizontal = false),
            state = guideList,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(rows, key = { _, g -> g[0].channel.key }) { i, g ->
                val m = g[0]
                androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) {
                if (headed) headingAt[i]?.let { sec ->
                    Row(Modifier.fillMaxWidth().padding(start = 2.dp, top = if (i == 0) 0.dp else 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiveText(sec.title.uppercase(), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.spokenHeading().weight(1f, fill = false))
                        if (sec.addon) {
                            Spacer(Modifier.width(6.dp))
                            LiveText(
                                androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_addon_tag), color = SportsLook.Dim, size = SportsType.Tiny, weight = FontWeight.Bold,
                                modifier = Modifier.border(1.dp, SportsLook.Border, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        LiveText("${sec.channels.size}", color = SportsLook.Dim, size = SportsType.Tiny)
                    }
                }
                val guide = if (m.channel.sourceId == SportsAddonSource.SOURCE_ID) null else guideLine(context, ev, m, onNow(m.channel.key), now, use24h)
                Row(
                    Modifier.fillMaxWidth().sportsFrame(false, accent = NuvioTheme.colors.Secondary, radius = 12.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OneLine(m.channel.name, NuvioColors.TextPrimary, SportsType.Body, FontWeight.ExtraBold, Modifier.weight(1f, fill = false))
                            m.quality?.let {
                                Spacer(Modifier.width(6.dp))
                                LiveText(it, color = NuvioTheme.colors.Secondary, size = SportsType.Tiny, weight = FontWeight.Black)
                            }
                        }
                        if (guide != null) GuideLineText(guide, modifier = Modifier.padding(top = 2.dp))
                        else if (m.channel.sourceId == SportsAddonSource.SOURCE_ID) LiveText(sportsText(R.string.sportsui_addon_stream, m.channel.sourceName), color = SportsLook.Dim, size = SportsType.Tiny)
                        else if (!m.sure) LiveText(sportsText(R.string.sportsui_might_show), color = SportsLook.Dim, size = SportsType.Tiny)
                    }
                    Spacer(Modifier.width(8.dp))
                    SportsAction("▶  " + sportsText(R.string.sportsui_watch), modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { onWatch(m) }
                    if (com.nuvio.tv.mobile.rememberMultiviewOffered()) {
                        Spacer(Modifier.width(6.dp))
                        SportsAction("▦  " + sportsText(R.string.sportsui_multiview)) { onMultiview(m) }
                    }
                }
                }
            }
        }
    }
    // Add-on streams can arrive after it opens: the first Watch gets the focus once there's a row.
    LaunchedEffect(rows.isNotEmpty()) { if (rows.isNotEmpty()) { kotlinx.coroutines.delay(80); runCatching { first.requestFocus() } } }
}
