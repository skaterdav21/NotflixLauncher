package com.nuvio.tv.livetv.calendar

import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.tv.livetv.sports.SportsLook
import com.nuvio.tv.livetv.sports.bandColor
import com.nuvio.tv.livetv.ui.LIVE_RED
import com.nuvio.tv.livetv.ui.LiveTag
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.theme.NuvioTheme
import java.time.LocalDate

/**
 * A game: the card split into two plain halves, each in a dark version of its own team's colour
 * (the colours never blend), a stripe in the real colours along the bottom, both logos the same
 * size, and the score (or "vs") written plainly in the middle, with no box behind it. The winner of a finished game stays bright and the other team is dimmed.
 *
 * [standalone]: nothing else on the card says when it starts or that it is live (the month's day
 * cells and the big picture behind the hero), so the middle says so itself.
 */
@Composable
internal fun GameArt(e: CalendarEntry, use24h: Boolean, big: Boolean, modifier: Modifier, standalone: Boolean = big) {
    val a = e.teams.getOrNull(0)
    val b = e.teams.getOrNull(1)
    val theme = NuvioTheme.colors
    val ink = Color(0xFF0B0C10)
    val plain = NoTeamColor
    val ca = a?.color?.let { Color(it).copy(alpha = 1f) } ?: plain
    val cb = b?.color?.let { Color(it).copy(alpha = 1f) } ?: plain
    // A team colour dark enough to sit behind white text, in a big flat area.
    fun band(c: Color): Color {
        val l = c.luminance()
        return androidx.compose.ui.graphics.lerp(c, ink, if (l > 0.5f) 0.62f else if (l > 0.25f) 0.48f else 0.36f)
    }
    val sa = a?.score?.toIntOrNull()
    val sb = b?.score?.toIntOrNull()
    val hasScore = a?.score != null && b?.score != null
    val finished = hasScore && !e.live
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(ink)) {
        val compact = !big && maxHeight < 80.dp
        val logo = if (big) 120.dp else (maxHeight * 0.40f).coerceIn(24.dp, 52.dp)
        // Room kept clear on each logo's inner side for the box in the middle.
        val inner = if (big) 70.dp else if (compact) 12.dp else 22.dp
        val top = if (big || compact) 0.dp else 12.dp
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight().background(band(ca)), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(end = inner, top = top)) {
                    TeamMark(a, logo, big, compact, dim = finished && sa != null && sb != null && sa < sb)
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(band(cb)), contentAlignment = Alignment.Center) {
                Box(Modifier.padding(start = inner, top = top)) {
                    TeamMark(b, logo, big, compact, dim = finished && sa != null && sb != null && sb < sa)
                }
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (big) 6.dp else 3.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().background(ca))
            Box(Modifier.weight(1f).fillMaxHeight().background(cb))
        }
        // The score (or "vs") sits straight on the two colours, no box behind it.
        Column(
            Modifier
                .align(Alignment.Center)
                .offset(y = if (big || compact) 0.dp else 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            when {
                hasScore -> {
                    val text = "${a?.score} – ${b?.score}"
                    val base = if (big) 40f else if (compact) 13f else 19f
                    // A long score (112 – 124) steps down instead of squeezing the logos.
                    val factor = if (text.length >= 9) 0.78f else if (text.length >= 7) 0.9f else 1f
                    LiveText(text, size = (base * factor).sp, weight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, shadow = true)
                }
                standalone -> LiveText(
                    e.airMs?.let { formatClock(it, use24h) } ?: "vs",
                    size = if (big) 34.sp else if (compact) 12.sp else 16.sp, weight = FontWeight.ExtraBold,
                    color = Color.White, maxLines = 1, shadow = true
                )
                else -> LiveText(stringResource(R.string.iptv_calendar_vs), size = if (compact) 11.sp else 14.sp, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.9f), shadow = true)
            }
            when {
                e.live && standalone -> LiveTag(stringResource(R.string.iptv_gx_tag_live), LIVE_RED, Color.White)
                finished && !compact -> LiveText(stringResource(R.string.iptv_calendar_final), size = if (big) 14.sp else 10.sp, weight = FontWeight.Bold, color = Color.White.copy(alpha = 0.85f), shadow = true)
                else -> Unit
            }
        }
    }
}

/**
 * A game on the Calendar, drawn like the cards on the Sports hub: the league and a LIVE / TODAY /
 * FINAL badge on top, each team on its own colour band (with its score), and the time and channel
 * along the bottom. Fills whatever size it's given.
 */
@Composable
internal fun GameHubCard(e: CalendarEntry, use24h: Boolean, live: Boolean, st: CalendarLiveStatus, modifier: Modifier = Modifier) {
    val a = e.teams.getOrNull(0)
    val b = e.teams.getOrNull(1)
    val hasScore = a?.score != null && b?.score != null
    val finished = hasScore && !live
    val sa = a?.score?.toDoubleOrNull()
    val sb = b?.score?.toDoubleOrNull()
    val tied = sa != null && sa == sb
    val shape = RoundedCornerShape(5.dp)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.background(SportsLook.Card)) {
        val bandH = ((maxHeight - 44.dp) / 2).coerceAtLeast(18.dp)
        val logo = (bandH * 0.74f).coerceIn(14.dp, 30.dp)
        val nameSize = if (bandH >= 30.dp) 13.sp else 11.sp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().height(22.dp).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(e.league ?: "", color = Color(0xFFB4B9C6), size = 9.sp, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (st != CalendarLiveStatus()) { LiveBadges(st, compact = true); Spacer(Modifier.width(4.dp)) }
                when {
                    live -> LiveText(stringResource(R.string.iptv_calendar_live), modifier = Modifier.clip(shape).background(SportsLook.Live).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    finished -> LiveText(stringResource(R.string.iptv_calendar_final), modifier = Modifier.clip(shape).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    e.day == LocalDate.now() -> {
                        val ring = NuvioTheme.colors.Secondary
                        LiveText(stringResource(R.string.iptv_calendar_today), modifier = Modifier.clip(shape).background(ring.copy(alpha = 0.16f)).border(1.dp, ring.copy(alpha = 0.6f), shape).padding(horizontal = 5.dp, vertical = 1.dp), color = Color.White, size = 8.sp, weight = FontWeight.Black)
                    }
                    else -> Unit
                }
            }
            listOf(a, b).forEachIndexed { i, t ->
                val c = bandColor(t?.color?.let { Color(it).copy(alpha = 1f) } ?: NoTeamColor)
                val mine = (if (i == 0) sa else sb)
                val other = (if (i == 0) sb else sa)
                val dim = hasScore && !tied && mine != null && other != null && mine < other
                Row(
                    Modifier.fillMaxWidth().height(bandH)
                        .background(Brush.horizontalGradient(0f to c.copy(alpha = 0.92f), 0.7f to c.copy(alpha = 0.28f), 1f to c.copy(alpha = 0.05f)))
                        .padding(start = 8.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(logo), contentAlignment = Alignment.Center) {
                        if (t?.logo != null) {
                            com.nuvio.tv.livetv.sports.SportsLogoImage(t.logo, logo, t.name, Modifier.fillMaxSize())
                        } else {
                            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(t?.color?.let { Color(it).copy(alpha = 1f) } ?: NoTeamColor), contentAlignment = Alignment.Center) {
                                LiveText((t?.abbr ?: t?.name?.take(3)?.uppercase()).orEmpty(), size = 8.sp, weight = FontWeight.ExtraBold, color = Color.White)
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    LiveText(
                        t?.name ?: t?.abbr ?: "", modifier = Modifier.weight(1f),
                        color = if (dim) Color.White.copy(alpha = 0.75f) else Color.White, size = nameSize, weight = FontWeight.ExtraBold
                    )
                    if (hasScore) LiveText(t?.score.orEmpty(), color = if (dim) Color.White.copy(alpha = 0.5f) else Color.White, size = if (bandH >= 30.dp) 20.sp else 14.sp, weight = FontWeight.Black)
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveText(if (live) stringResource(R.string.iptv_calendar_ui_on_now) else cardTime(e, use24h), color = Color.White, size = 9.sp, weight = FontWeight.Black, modifier = Modifier.weight(1f))
                (e.guide?.channelName ?: e.network)?.let {
                    LiveText(
                        it, modifier = Modifier.widthIn(max = 72.dp).clip(shape).background(Color.White.copy(alpha = 0.1f)).padding(horizontal = 5.dp, vertical = 1.dp),
                        color = Color.White, size = 8.sp, weight = FontWeight.Black
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamMark(t: CalendarTeam?, size: Dp, big: Boolean, compact: Boolean, dim: Boolean) {
    val theme = NuvioTheme.colors
    Column(
        Modifier.graphicsLayer { alpha = if (dim) 0.55f else 1f },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            if (t?.logo != null) {
                com.nuvio.tv.livetv.sports.SportsLogoImage(t.logo, size, t.name, Modifier.fillMaxSize())
            } else {
                // No logo: the team's colour with its letters.
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(t?.color?.let { Color(it).copy(alpha = 1f) } ?: theme.BackgroundElevated),
                    contentAlignment = Alignment.Center
                ) {
                    LiveText(
                        t?.abbr ?: t?.name?.take(3)?.uppercase() ?: "",
                        size = if (big) 30.sp else if (compact) 9.sp else 13.sp, weight = FontWeight.ExtraBold, color = Color.White
                    )
                }
            }
        }
        // The big one is the header's backdrop: its headline already names both teams, and a name under the logo
        // lands in the fade behind the tab row ("Kentucky" showed through between the tabs, Dec 13).
        if (!compact && !big) {
            LiveText(
                (t?.abbr ?: t?.name) ?: "",
                size = if (big) 16.sp else 12.sp, weight = FontWeight.Bold, color = theme.TextPrimary, shadow = true
            )
        }
    }
}

// -------------------------------------------------------------------- the week
