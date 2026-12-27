@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.nuvio.tv.livetv.mui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.GameExtras
import com.nuvio.tv.livetv.sports.GameState
import com.nuvio.tv.livetv.sports.Side
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsEvent
import com.nuvio.tv.livetv.sports.cornerStatus
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.ui.util.datePattern
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ Info (board 3)

internal fun LazyListScope.infoTab(ev: SportsEvent, x: GameExtras?, use24h: Boolean, settings: com.nuvio.tv.livetv.sports.SportsSettings) {
    item(key = "in:all") {
        val ctx = LocalContext.current
        val sport = SportsCatalog.league(ev.leagueId)?.sport ?: Sport.OTHER
        val us = SportsCatalog.regionOf(settings) == "US"
        val rows = buildList {
            if (ev.hasTime) add((if (sport == Sport.FOOTBALL) stringResource(R.string.msp_kickoff) else stringResource(R.string.msp_starts)) to
                (SimpleDateFormat(datePattern("EEEdMMM"), Locale.getDefault()).format(Date(ev.startMs)) + " · " + formatClock(ev.startMs, use24h)))
            if (x != null) {
                listOfNotNull(x.venue, x.city).joinToString(", ").ifBlank { null }?.let { add(stringResource(R.string.msp_stadium) to it) }
                x.referee?.let { add(stringResource(R.string.msp_referee) to it) }
                x.attendance?.let { add(stringResource(R.string.msp_attendance) to String.format(Locale.getDefault(), "%,d", it)) }
                x.tempF?.let { f -> add(stringResource(R.string.msp_weather) to listOfNotNull(x.conditions, if (us) "$f°F" else "${Math.round((f - 32) / 1.8)}°C").joinToString(" · ")) }
            }
            if (ev.broadcasts.isNotEmpty()) add(stringResource(R.string.msp_on_tv) to ev.broadcasts.joinToString(" · "))
            ev.subtitle?.takeIf { it.isNotBlank() }?.let { add(stringResource(R.string.msp_round) to it) }
        }
        ReadBlock {
            rows.forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    MuiText(k, size = 16, color = Mui.Dim, modifier = Modifier.width(150.dp))
                    MuiText(v, size = 16, maxLines = 2, modifier = Modifier.weight(1f))
                }
            }
            if (rows.isEmpty()) MuiText(cornerStatus(ctx, ev, use24h, settings.hideScores), size = 16, color = Mui.Dim)
        }
    }
}

// ------------------------------------------------------------------ Players and Win Chance

internal fun LazyListScope.playersTab(x: GameExtras, sides: List<Side>) {
    item(key = "pl:all") {
        val colors = sides.associate { it.team.id to rememberTeamPaint(it.team) }
        ReadBlock {
            x.performers.groupBy { it.category }.forEach { (cat, list) ->
                SectionHead(cat, Modifier.padding(top = 4.dp, bottom = 2.dp))
                list.forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(colors[p.teamId] ?: Mui.Track))
                        Spacer(Modifier.width(10.dp))
                        MuiText(p.name, size = 16, strong = true, modifier = Modifier.widthIn(max = 260.dp))
                        Spacer(Modifier.width(10.dp))
                        MuiText(p.line, size = 15, color = Mui.Dim, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (x.standouts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                x.standouts.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(colors[s.teamId] ?: Mui.Track))
                        Spacer(Modifier.width(10.dp))
                        MuiText(s.name, size = 15, modifier = Modifier.widthIn(max = 260.dp))
                        Spacer(Modifier.width(10.dp))
                        MuiText(s.line, size = 14, color = Mui.Dim, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

internal fun LazyListScope.chanceTab(ev: SportsEvent, x: GameExtras, sides: List<Side>) {
    item(key = "wc:all") {
        val home = sides.firstOrNull { it.home }
        val away = sides.firstOrNull { !it.home }
        val homeColor = home?.team?.let { rememberTeamPaint(it) } ?: Mui.accent
        val awayColor = away?.team?.let { rememberTeamPaint(it) } ?: Mui.Track
        ReadBlock {
            SectionHead(stringResource(R.string.iptv_sports_heading_win_probability))
            Spacer(Modifier.height(8.dp))
            val h = x.homeWin
            val a = x.awayWin
            if (h != null && a != null) {
                val ahead = if (h >= a) home else away
                MuiText("${ahead?.team?.name ?: ""} ${Math.round(maxOf(h, a))}%", size = 24, strong = true)  // theme-check: ok: only a name and a number
                Spacer(Modifier.height(8.dp))
                val parts = buildList {
                    add(Triple(h, homeColor, home?.team?.abbr ?: ""))
                    x.draw?.let { add(Triple(it, Mui.Track, stringResource(R.string.iptv_sports_draw_side))) }
                    add(Triple(a, if (awayColor == homeColor) Mui.Track else awayColor, away?.team?.abbr ?: ""))
                }.filter { it.first > 0.5 }
                Row(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(6.dp))) {
                    parts.forEach { (p, c, _) ->
                        Box(Modifier.weight(p.toFloat()).fillMaxHeight().background(c), contentAlignment = Alignment.Center) {
                            if (p >= 12) MuiText("${Math.round(p)}%", size = 12, strong = true)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    parts.forEach { (_, _, label) -> MuiText(label.uppercase(Locale.getDefault()), size = 12, color = Mui.Dim) }
                }
            }
            if (x.winHistory.size >= 2) {
                Spacer(Modifier.height(12.dp))
                val line = if (x.winHistory.last() >= 0.5f) homeColor else awayColor
                val mid = Color.White.copy(alpha = 0.15f)
                Canvas(Modifier.fillMaxWidth().height(80.dp)) {
                    val y = size.height / 2
                    drawLine(mid, Offset(0f, y), Offset(size.width, y), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                    val path = Path()
                    x.winHistory.forEachIndexed { i, p ->
                        val px = size.width * i / (x.winHistory.size - 1)
                        val py = size.height * (1f - p.coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    drawPath(path, line, style = Stroke(width = 4f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MuiText(stringResource(R.string.iptv_sports_win_start), size = 12, color = Mui.Dim)
                    MuiText(if (ev.state == GameState.LIVE) stringResource(R.string.iptv_sports_now_heading) else stringResource(R.string.iptv_sports_win_end), size = 12, color = Mui.Dim)
                }
            }
        }
    }
}
