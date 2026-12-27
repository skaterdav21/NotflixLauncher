package com.nuvio.tv.livetv.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.CardLook
import com.nuvio.tv.livetv.mui.CardStyles
import com.nuvio.tv.livetv.mui.LEAGUE_MARK_FRACTION
import com.nuvio.tv.livetv.mui.MatchCardArt
import com.nuvio.tv.livetv.mui.MuiTeamLogo
import com.nuvio.tv.livetv.mui.MuiText
import com.nuvio.tv.livetv.mui.companion
import com.nuvio.tv.livetv.mui.officialLeagueColor
import com.nuvio.tv.livetv.mui.rememberLeagueLogo
import com.nuvio.tv.livetv.mui.rememberTeamPaint
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsLogoImage

/* A game on the Calendar, drawn as Sports draws it (MuiMatchCard): the same colours, design and crests. */

/** A card this narrow (a line in the month) has the two crests alone. */
private val WITH_LEAGUE_FROM = 80.dp

/** A game's name in full, as Sports writes it ("Kent State at Kentucky"); any other entry's title. */
@Composable
internal fun muiGameTitle(e: CalendarEntry): String {
    if (e.spoiler || e.kind != CalendarKind.GAME || e.teams.size != 2) return e.title
    val homeFirst = e.leagueId?.let { SportsCatalog.league(it) }?.sport?.homeFirst == true
    return stringResource(if (homeFirst) R.string.sports_match_vs else R.string.sports_match_at, e.teams[0].name, e.teams[1].name)
}

/**
 * Both teams' colours in the design picked in Sports settings, with their crests over them. The league's mark is between
 * the crests at the bottom: the top has the Calendar's day and time. An event without two teams shows its logo ([mark] is its size).
 */
@Composable
internal fun MuiCalGameArt(e: CalendarEntry, mark: Dp) {
    if (e.teams.size != 2) {
        if (e.poster != null) AsyncImage(model = e.poster, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(mark * 1.4f))
        return
    }
    val (left, right) = e.teams
    val league = e.leagueId?.let { SportsCatalog.league(it) }
    // Tennis players have no crests: the tournament's colours and both names, as on Sports.
    val players = league?.sport == Sport.TENNIS
    val official = officialLeagueColor(league)
    val c1 = if (players) official else rememberTeamPaint(left)
    val c2 = if (players) companion(official) else rememberTeamPaint(right)
    val style = CardStyles.current
    val look = CardLook.cfg(style)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth
        val tall = maxHeight
        val full = wide >= WITH_LEAGUE_FROM
        MatchCardArt(style, c1, c2, left.takeIf { full && !players }, right.takeIf { full && !players }, Modifier.fillMaxSize())
        if (players) {
            if (full) Column(Modifier.align(Alignment.Center).padding(horizontal = 10.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                MuiText(left.name, size = 13, strong = true)
                MuiText(right.name, size = 13, strong = true)
            }
            return@BoxWithConstraints
        }
        // A narrow upright picture (the month's list) has less room across than down.
        val crest = minOf(tall * look.crest.toFloat(), wide * 0.44f)
        val spread = look.cgap.toFloat() * 0.5f
        listOf(left to 0.5f - spread, right to 0.5f + spread).forEach { (team, at) ->
            Box(Modifier.align(Alignment.TopStart).offset(x = wide * at - crest / 2f, y = tall * 0.555f - crest / 2f)) {
                MuiTeamLogo(team, crest, halo = full, haloAlpha = look.halo.toFloat())
            }
        }
        val badge = if (full) rememberLeagueLogo(league) else null
        if (!badge.isNullOrBlank()) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = tall * 0.06f)) {
            SportsLogoImage(badge, tall * LEAGUE_MARK_FRACTION, null)
        }
    }
}
