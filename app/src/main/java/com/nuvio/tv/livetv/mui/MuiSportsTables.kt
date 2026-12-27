package com.nuvio.tv.livetv.mui

import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.components.skinCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import coil3.compose.AsyncImage
import com.nuvio.tv.livetv.sports.League
import com.nuvio.tv.livetv.sports.SportsCatalog
import com.nuvio.tv.livetv.sports.SportsImages
import com.nuvio.tv.livetv.sports.SportsViewModel
import com.nuvio.tv.livetv.sports.Standings
import com.nuvio.tv.livetv.sports.TeamInfo
import com.nuvio.tv.livetv.sports.mayHaveTable
import com.nuvio.tv.livetv.sports.tableLeagues
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.mobile.rememberIsMobileView
import kotlinx.coroutines.flow.first

/*
 * Sports' Tables page: the leagues you follow as round badges, and the picked one's table. OK on a team: its card.
 */

/** The place, the crest and the name beside a table's columns on an upright phone. */
private val UPRIGHT_NAME = 250.dp

@Composable
internal fun MuiTables(
    vm: SportsViewModel,
    selected: String?,
    follows: com.nuvio.tv.livetv.sports.SportsFollows,
    onMenu: (League) -> Unit,
    /** OK on a team: its card. */
    onTeam: (String, com.nuvio.tv.livetv.sports.StandingsRow, com.nuvio.tv.livetv.sports.Standings) -> Unit = { _, _, _ -> },
    onSelect: (String) -> Unit,
) {
    val leagues = remember(follows) {
        vm.repo.tableLeagues(follows).ifEmpty { vm.repo.activeLeagues().filter { vm.repo.mayHaveTable(it) }.take(30) }
    }
    val current = selected?.takeIf { id -> leagues.any { it.id == id } } ?: leagues.firstOrNull()?.id
    if (leagues.isEmpty()) { Note(stringResource(R.string.mui_follow_teams_and_leagues_to_build_my_s)); return }
    val leagueRow = rememberLazyListState()
    LazyRow(state = leagueRow, horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(start = 4.dp, end = 48.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).rowEdgeFade(leagueRow)) {
        itemsIndexed(leagues, key = { _, l -> l.id }) { i, l ->
            LeagueCircle(l.short, l, current == l.id, Modifier.stopAtSportsRowEnd(i == leagues.lastIndex),
                onLong = { onMenu(l) }, onClick = { onSelect(l.id) })
        }
    }
    if (current == null) return
    val league = SportsCatalog.league(current)
    // Done (true) once the answer is in: a league with no table then says so, instead of "Loading" for ever.
    val st by produceState<Pair<Boolean, Standings?>>(false to null, current) {
        value = false to null
        value = true to runCatching { vm.repo.standings(current) }.getOrNull()
    }
    MuiText(league?.name ?: "", size = 20, weight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
    val table = st.second
    if (table == null) { Note(if (st.first) stringResource(R.string.sports_no_table_for, league?.name.orEmpty()) else stringResource(R.string.sportsui_getting_table)); return }
    val cols = table.columns.take(8)
    // Upright on a phone the columns are wider than the screen: the table slides sideways.
    val upright = rememberIsMobileView()
    Box(Modifier.fillMaxSize().mobileScrollX()) {
    LazyColumn((if (upright) Modifier.fillMaxHeight().width(UPRIGHT_NAME + 58.dp * cols.size) else Modifier.fillMaxSize()).padding(end = if (upright) UPRIGHT_EDGE else 48.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        table.groups.forEach { g ->
            if (table.groups.size > 1) item(key = "g:${g.name}") { MuiText(g.name, size = 15, color = Mui.Dim, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)) }
            item(key = "c:${g.name}") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
                    Spacer(Modifier.width(120.dp)); Spacer(Modifier.weight(1f))
                    cols.forEach { MuiText(it.label, size = 12, color = Mui.Dim, modifier = Modifier.width(58.dp), weight = FontWeight.SemiBold) }
                }
            }
            items(g.rows, key = { "r:${g.name}:${it.id}" }) { r ->
                MuiFocusBox(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), row = true, onClick = { onTeam(current, r, table) }) { focused ->
                    Row(
                        Modifier.fillMaxWidth().height(46.dp).skinCard(RoundedCornerShape(12.dp), if (focused) Color.Transparent else Mui.Card)
                            .drawBehind { r.zone?.let { drawRect(Color(it.color), size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) } }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MuiText("${r.pos}", size = 15, weight = FontWeight.Bold, modifier = Modifier.width(36.dp))
                        Box(Modifier.size(28.dp)) {
                            // The table's own crest when it has one; every club without one (CAF Confederation Cup, Brasileirao,
                            // the Algerian league...) is looked up through the logo providers.
                            val rowTeam = remember(r.id, current) { TeamInfo(current, r.id, r.name, r.name, r.abbr, null, null, null, r.logo) }
                            val rowLogo = rememberTeamLogoUrl(rowTeam)
                            if (!rowLogo.isNullOrBlank()) AsyncImage(model = com.nuvio.tv.livetv.sports.SportsImages.secure(rowLogo), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(12.dp))
                        MuiText(r.name, size = 15, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        cols.forEach { c -> MuiText(r.values[c.key] ?: "", size = 14, modifier = Modifier.width(58.dp)) }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun LeagueCircle(text: String, league: League?, selected: Boolean, modifier: Modifier, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    MuiFocusBox(modifier.size(56.dp), shape = CircleShape, scale = 1f, onClick = onClick, onLong = onLong) { focused ->
        Box(
            Modifier.fillMaxSize()
                .drawBehind { if (selected && !focused) drawCircle(Mui.accent, radius = size.minDimension / 2f + 2.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx())) },
            contentAlignment = Alignment.Center,
        ) {
            LeagueDisc(league, 52.dp, null, text)
        }
    }
}
