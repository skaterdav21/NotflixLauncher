@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.sports

import com.nuvio.tv.ui.theme.NuvioPrimitives

import com.nuvio.tv.ui.theme.NuvioColors

import com.nuvio.tv.R
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.ui.LiveText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

/** The video's height on a wide game page (16:9), leaving room for the tabs under it. */
private val GAME_VIDEO_HEIGHT = 216.dp
private const val GAME_VIDEO_ASPECT_RATIO = 16f / 9f
private val GAME_SCORE_MIN_WIDTH = 144.dp
private val GAME_VIDEO_MIN_WIDTH = 160.dp
private val GAME_SCORE_GAP = 12.dp

/** The game page's "Watch on" column. */
internal val WATCH_WIDTH = 360.dp

/** How far down the page the teams' colours reach while something plays. */
internal val TEAM_WASH_HEIGHT = 300.dp

@Composable
internal fun GamePreviewHeader(
    ev: SportsEvent,
    sides: List<Side>,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    sport: Sport,
    videoSlot: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableVideoWidth = maxWidth - GAME_SCORE_MIN_WIDTH - GAME_SCORE_GAP
        if (availableVideoWidth >= GAME_VIDEO_MIN_WIDTH) {
            val videoWidth = minOf(GAME_VIDEO_HEIGHT * GAME_VIDEO_ASPECT_RATIO, availableVideoWidth)
            Row(Modifier.fillMaxWidth()) {
                videoSlot(Modifier.width(videoWidth).aspectRatio(GAME_VIDEO_ASPECT_RATIO))
                Spacer(Modifier.width(GAME_SCORE_GAP))
                GameScoreColumn(
                    ev, sides, hideScores, now, use24h, sport,
                    Modifier.weight(1f).heightIn(min = videoWidth / GAME_VIDEO_ASPECT_RATIO)
                )
            }
        } else {
            val videoWidth = minOf(maxWidth, GAME_VIDEO_MIN_WIDTH)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                GameScoreColumn(ev, sides, hideScores, now, use24h, sport, Modifier.fillMaxWidth(), compact = true)
                videoSlot(Modifier.width(videoWidth).aspectRatio(GAME_VIDEO_ASPECT_RATIO))
            }
        }
    }
}

/** The two teams' colours across the top of a game page, one each side, fading out downwards. */
@Composable
internal fun TeamColourWash(sides: List<Side>, modifier: Modifier) {
    val a = bandColor(teamColor(sides[0].team))
    val b = bandColor(teamColor(sides[1].team))
    // The video window's corners are painted with the wash too (SportsPageWash).
    androidx.compose.runtime.DisposableEffect(a, b) {
        SportsPageWash.colors = a to b
        onDispose { SportsPageWash.colors = null; SportsPageWash.bounds = null }
    }
    Box(
        modifier
            .onGloballyPositioned { SportsPageWash.bounds = it.boundsInRoot() }
            .drawBehind { drawTeamWash(a, b, androidx.compose.ui.geometry.Offset.Zero, size) }
    )
}

/**
 * Beside the video on a game page: the two teams big (logo, name, record, score; the beaten side
 * dimmed), the state (LIVE clock, FINAL), and the score by period. Too narrow for that: the
 * small version (abbreviations and scores).
 */
@Composable
private fun GameScoreColumn(
    ev: SportsEvent,
    sides: List<Side>,
    hideScores: Boolean,
    now: Long,
    use24h: Boolean,
    sport: Sport,
    modifier: Modifier,
    compact: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val showScore = ev.hasScore && !hideScores && ev.state != GameState.PRE
    val live = ev.state == GameState.LIVE
    BoxWithConstraints(modifier, propagateMinConstraints = true) {
        val wide = !compact && maxWidth >= 240.dp && sides.size == 2
        if (!wide) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (sides.size == 2) {
                    sides.forEach { s ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                TeamLogo(s.team, 22.dp)
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    LiveText(s.rankedName(s.team.abbr.ifBlank { s.team.name }), color = NuvioColors.TextPrimary, size = SportsType.Body, weight = FontWeight.ExtraBold)
                                    if (sport == Sport.AMERICAN_FOOTBALL && !hideScores) s.record?.let { LiveText(it, size = SportsType.Tiny, color = SportsLook.Dim) }
                                }
                                if (s.onOffense && live && !hideScores) OffensiveMarker(sport, s, SportsType.Body)
                            }
                            if (showScore) {
                                LiveText(s.score.orEmpty(), modifier = Modifier.padding(start = 4.dp),
                                    color = NuvioColors.TextPrimary, size = SportsType.Large, weight = FontWeight.Black)
                            }
                        }
                    }
                } else {
                    LiveText(ev.title, color = NuvioColors.TextPrimary, size = SportsType.Body, weight = FontWeight.ExtraBold, maxLines = 3)
                }
                LiveText(
                    (if (live) "● " else "") + cornerStatus(context, ev, use24h, hideScores),
                    color = if (live) SportsLook.Live else SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Black, maxLines = 2
                )
                if (live) GameProgress(progressOf(ev, now))
            }
            return@BoxWithConstraints
        }
        val lead = if (showScore) sides.maxByOrNull { it.score?.toDoubleOrNull() ?: 0.0 } else null
        val tied = showScore && sides[0].score == sides[1].score
        val periods = showScore && sides.any { it.periods.isNotEmpty() } && (sport != Sport.RUGBY || periodsAddUp(sides))
        Column(Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp), verticalArrangement = Arrangement.Center) {
            sides.forEach { s ->
                val dim = showScore && !tied && s != lead && ev.state == GameState.POST
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 5.dp).graphicsLayer { alpha = if (dim) 0.62f else 1f },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TeamLogo(s.team, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        LiveText(s.rankedName(), color = NuvioColors.TextPrimary, size = SportsType.Large, weight = FontWeight.Black, maxLines = 1)
                        LiveText(
                            listOfNotNull(s.team.fullName.takeIf { it.isNotBlank() && it != s.team.name }, s.record?.takeIf { !hideScores }).joinToString(" · "),
                            color = NuvioColors.TextPrimary.copy(alpha = 0.72f), size = SportsType.Small, maxLines = 1
                        )
                    }
                    if (s.onOffense && live && !hideScores) OffensiveMarker(sport, s, SportsType.Large)
                    if (showScore) LiveText(s.score.orEmpty(), color = NuvioColors.TextPrimary, size = SportsType.Display, weight = FontWeight.Black)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveText(
                    (if (live) "● " else "") + cornerStatus(context, ev, use24h, hideScores).uppercase(),
                    color = NuvioColors.TextPrimary, size = SportsType.Tiny, weight = FontWeight.Black, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp))
                        .background(if (live) SportsLook.Live else NuvioPrimitives.black.copy(alpha = 0.42f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
                if (periods) {
                    Spacer(Modifier.width(10.dp))
                    OneLine(periodLine(sides, sport), NuvioColors.TextPrimary.copy(alpha = 0.8f), SportsType.Small, FontWeight.SemiBold, Modifier.weight(1f))
                }
            }
            if (live) {
                Spacer(Modifier.height(6.dp))
                GameProgress(progressOf(ev, now))
            }
        }
    }
}

/** "Q1 14–3 · Q2 20–7 · Q3 8–11 · Q4 3–6": the score in each period, in the sport's team order. */
private fun periodLine(sides: List<Side>, sport: Sport): String {
    val n = sides.maxOf { it.periods.size }
    val prefix = when (sport) {
        Sport.AMERICAN_FOOTBALL -> "Q"
        Sport.BASKETBALL -> "Q"
        Sport.HOCKEY -> "P"
        Sport.FOOTBALL, Sport.RUGBY, Sport.HANDBALL -> "H"
        else -> ""
    }
    return (0 until n).joinToString(" · ") { i ->
        val label = if (prefix.isEmpty()) "${i + 1}" else if (prefix == "Q" && i >= 4) "OT" else if (prefix == "P" && i >= 3) "OT" else "$prefix${i + 1}"
        "$label ${sides[0].periods.getOrNull(i) ?: "–"}–${sides[1].periods.getOrNull(i) ?: "–"}"
    }
}

/**
 * Whether each side's scores by period add up to its score. ESPN's live rugby leaves them at 0
 * all game, which showed 0-0 halves beside a 32-12 score: for rugby such a table is left out.
 */
internal fun periodsAddUp(sides: List<Side>): Boolean = sides.all { s ->
    val total = s.score?.toDoubleOrNull() ?: return@all true
    val parts = s.periods.map { it.toDoubleOrNull() ?: return@all true }
    parts.isEmpty() || kotlin.math.abs(parts.sum() - total) < 0.01
}

@androidx.annotation.StringRes
internal fun periodHeading(sport: Sport): Int = when (sport) {
    Sport.BASEBALL -> R.string.iptv_sports_by_inning
    Sport.HOCKEY -> R.string.iptv_sports_by_period
    Sport.FOOTBALL, Sport.RUGBY, Sport.HANDBALL -> R.string.iptv_sports_by_half
    Sport.AMERICAN_FOOTBALL -> R.string.iptv_sports_by_quarter
    else -> R.string.iptv_sports_by_period
}

@Composable
internal fun PeriodTable(sides: List<Side>) {
    val n = sides.maxOf { it.periods.size }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            (1..n).forEach { LiveText(if (it > 9) "E$it" else "$it", color = SportsLook.Faint, size = SportsType.Tiny, weight = FontWeight.Bold, modifier = Modifier.width(30.dp)) }
            LiveText("T", color = SportsLook.Faint, size = SportsType.Tiny, weight = FontWeight.Bold, modifier = Modifier.width(30.dp))
        }
        sides.forEach { s ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(SportsLook.Divider))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(teamColor(s.team)))
                Spacer(Modifier.width(7.dp))
                LiveText(s.team.name, size = SportsType.Small, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                (0 until n).forEach { i -> LiveText(s.periods.getOrNull(i) ?: "–", size = SportsType.Small, modifier = Modifier.width(30.dp)) }
                LiveText(s.score.orEmpty(), size = SportsType.Body, weight = FontWeight.Black, modifier = Modifier.width(30.dp))
            }
        }
    }
}

/**
 * Overview's box. Highlightable only when it holds more than fits: then Up/Down scroll it,
 * Up at the top goes back to the tabs, Down at the end goes on as usual.
 */
@Composable
internal fun ScrollingDetails(
    modifier: Modifier,
    state: androidx.compose.foundation.ScrollState,
    requester: FocusRequester,
    content: @Composable (Boolean) -> Unit
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val step = with(LocalDensity.current) { 72.dp.toPx() }
    val canScroll = state.maxValue > 0
    Box(
        modifier
            .focusRequester(requester)
            .focusProperties { canFocus = canScroll }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (state.canScrollForward) { scope.launch { state.animateScrollBy(step) }; true } else false
                    Key.DirectionUp -> if (state.canScrollBackward) { scope.launch { state.animateScrollBy(-step) }; true } else false
                    else -> false
                }
            }
            .focusable()
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(state)) { content(focused && canScroll) }
    }
}

/**
 * The first column's width: a place or round ("1", "QF") fits the narrow one; a fight card's
 * weight classes ("Middleweight") get room to be read instead of being cut to "Midd".
 */
internal fun standingPosWidth(rows: List<Standing>): androidx.compose.ui.unit.Dp =
    if (rows.any { it.pos.length > 4 }) 96.dp else 28.dp

@Composable
internal fun StandingRow(st: Standing, posWidth: androidx.compose.ui.unit.Dp = 28.dp) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(SportsLook.Divider))
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        LiveText(
            st.pos, size = SportsType.Small, weight = FontWeight.Black, maxLines = 1,
            color = if (st.pos == "1") SportsLook.Gold else NuvioColors.TextPrimary,
            modifier = Modifier.width(posWidth).padding(end = if (posWidth > 28.dp) 8.dp else 0.dp)
        )
        OneLine(st.name, NuvioColors.TextPrimary, SportsType.Small, FontWeight.Bold, modifier = Modifier.weight(1f))
        st.detail?.let { LiveText(it, color = SportsLook.Dim, size = SportsType.Small, weight = FontWeight.Bold) }
    }
}

@Composable
internal fun PlayRow(p: ScoringPlay, sport: Sport, sides: List<Side> = emptyList()) {
    // The scoring team (by its abbreviation): its colour along the line, its logo, its number bold.
    val scorer = p.teamAbbr?.let { ab -> sides.firstOrNull { it.team.abbr.equals(ab, ignoreCase = true) } }
    val c = scorer?.let { bandColor(teamColor(it.team)) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).height(30.dp).clip(RoundedCornerShape(7.dp))
            .then(
                if (c != null) Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to c.copy(alpha = 0.55f), 0.45f to c.copy(alpha = 0.12f), 0.8f to Color.Transparent))
                else Modifier
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(c ?: SportsLook.Divider))
        Spacer(Modifier.width(8.dp))
        LiveText(p.clock, color = NuvioColors.TextPrimary.copy(alpha = 0.75f), size = SportsType.Tiny, weight = FontWeight.Bold, modifier = Modifier.width(62.dp))
        if (scorer != null) {
            TeamLogo(scorer.team, 18.dp)
            Spacer(Modifier.width(6.dp))
        } else p.teamAbbr?.let { LiveText("$it  ", size = SportsType.Small, weight = FontWeight.Black) }
        OneLine(p.text, NuvioColors.TextPrimary, SportsType.Small, modifier = Modifier.weight(1f))
        if (p.awayScore != null && p.homeScore != null) {
            val first = if (sport.homeFirst) p.homeScore else p.awayScore
            val second = if (sport.homeFirst) p.awayScore else p.homeScore
            val firstScored = scorer != null && scorer.home == sport.homeFirst
            val secondScored = scorer != null && !firstScored
            Spacer(Modifier.width(8.dp))
            LiveText(first, color = if (secondScored) SportsLook.Dim else NuvioColors.TextPrimary, size = SportsType.Small, weight = if (firstScored) FontWeight.Black else FontWeight.SemiBold)
            LiveText(" – ", color = SportsLook.Dim, size = SportsType.Small)
            LiveText(second, color = if (firstScored) SportsLook.Dim else NuvioColors.TextPrimary, size = SportsType.Small, weight = if (secondScored) FontWeight.Black else FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
        }
    }
}

// ------------------------------------------------------------------ fixing the channel

/**
 * A game's scoring plays, kept up to date: asked again when the score changes, and every 30
 * seconds while it's on. (ESPN's play list can lag a little behind the score, so asking only
 * when the score changed could leave the newest goal out until the next one.)
 */
@Composable
internal fun rememberScoringPlays(ev: SportsEvent, hideScores: Boolean, viewModel: SportsViewModel): List<ScoringPlay> {
    var plays by remember(ev.id) { mutableStateOf<List<ScoringPlay>>(emptyList()) }
    val latest = androidx.compose.runtime.rememberUpdatedState(ev)
    LaunchedEffect(ev.id, ev.state, ev.away?.score, ev.home?.score, hideScores) {
        if (hideScores) return@LaunchedEffect
        while (true) {
            val e = latest.value
            if (e.state != GameState.PRE) plays = viewModel.plays(e)
            if (e.state != GameState.LIVE) break
            delay(30_000)
        }
    }
    return if (hideScores) emptyList() else plays
}
