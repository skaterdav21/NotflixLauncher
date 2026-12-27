package com.nuvio.tv.livetv.mui

import com.nuvio.tv.ui.components.MenuButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsMma
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.sports.Sport
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.TabLine

/*
 * The top of the Sports page. One line of pages (My Sports, All Events, League Networks, Tables) with the page's
 * buttons at the end, and under it, on All Events only, a second line of the sports by name.
 */

/** The four pages of Sports. A sport, a league and the UFC page are all part of All Events. */
internal enum class SportsTab(val label: Int) {
    MINE(R.string.mui_my_sports),
    EVENTS(R.string.mui_all_events),
    NETWORKS(R.string.iptv_sports_league_networks),
    TABLES(R.string.mui_tables),
}

/** The first line. [note]: the scores are old, or the channels are still being matched. */
@Composable
internal fun MuiSportsTopBar(
    tab: SportsTab,
    selectedTab: FocusRequester,
    reserveNavPill: Boolean,
    clock: String,
    note: (@Composable () -> Unit)?,
    onTab: (SportsTab) -> Unit,
    /** Hold OK on My Sports or All Events: which sports the second line shows. */
    onArrange: () -> Unit,
    onMultiview: (() -> Unit)?,
    onFollow: () -> Unit,
    onSettings: () -> Unit,
) {
    val tabs: @Composable () -> Unit = {
        SportsTab.entries.forEach { t ->
            MuiTab(stringResource(t.label), selected = t == tab, onLong = onArrange.takeIf { t == SportsTab.MINE || t == SportsTab.EVENTS }) { onTab(t) }
        }
    }
    val gear = com.nuvio.tv.ui.components.rememberSettingsButton(onSettings)
    val buttons: @Composable () -> Unit = {
        if (onMultiview != null) MuiTopRound(Icons.Outlined.GridView, stringResource(R.string.mui_multiview), onClick = onMultiview)
        MuiTopRound(Icons.Filled.StarBorder, stringResource(R.string.mui_follow), onClick = onFollow)
        MuiTopRound(Icons.Filled.Settings, stringResource(R.string.msp_sports_settings), iconOnly = true, modifier = gear.modifier, onClick = gear.onClick)
    }
    TabLine(selectedTab = selectedTab) {
        if (rememberIsMobileView()) MuiSportsUprightBar(buttons, tabs)
        // It starts after the navigation pill's measured edge. The tabs slide if a language makes them too long.
        else Row(
            Modifier.fillMaxWidth().height(MuiTopBarRowHeight).muiNavPillInset(reserveNavPill, MuiMargin)
                .onPreviewKeyEvent { e -> e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0 },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap),
        ) {
            Row(Modifier.weight(1f).muiTabStrip(), horizontalArrangement = Arrangement.spacedBy(MuiTopBarGap), verticalAlignment = Alignment.CenterVertically) { tabs() }
            buttons()
            note?.invoke()
            MuiBarClock(clock, Modifier.padding(start = MuiTopBarClockGap - MuiTopBarGap, end = MuiMargin))
        }
    }
}

/** The second line: All, then each sport by name in your own order, and UFC. */
@Composable
internal fun MuiSportsRow(
    sports: List<Sport>,
    /** Null: All. */
    picked: Sport?,
    showUfc: Boolean,
    ufcPicked: Boolean,
    selectedTab: FocusRequester,
    /** The day shown, on a button in front that opens the list of days. Null: a page without days (UFC, the leagues). */
    day: String?,
    onDay: () -> Unit,
    onAll: () -> Unit,
    onSport: (Sport) -> Unit,
    onUfc: () -> Unit,
    onArrange: () -> Unit,
    onHoldSport: (Sport) -> Unit,
    onHoldUfc: () -> Unit,
) {
    val scroll = rememberScrollState()
    TabLine(Modifier.fillMaxWidth(), selectedTab) { Row(verticalAlignment = Alignment.CenterVertically) {
        // It stays put while the sports slide.
        if (day != null) MenuButton(onDay) { place, open -> MuiSubTab("$day ▾", selected = false, place, onClick = open) }
        MuiCenterScroll {
        // The names fade where they run past an edge, on the side that has more.
        Box((if (day == null) Modifier.glowRoom() else Modifier).weight(1f).muiEdgeFade(start = if (scroll.canScrollBackward) 40.dp else 0.dp, end = if (scroll.canScrollForward) 56.dp else 0.dp)) {
            Row(
                Modifier.horizontalScroll(scroll)
                    .padding(start = if (day == null) GLOW_ROOM else SPORTS_ROW_ROOM, end = 48.dp, top = SPORTS_ROW_ROOM, bottom = SPORTS_ROW_ROOM),
                horizontalArrangement = Arrangement.spacedBy(SPORTS_ROW_ROOM), verticalAlignment = Alignment.CenterVertically,
            ) {
                MuiSubTab(stringResource(R.string.sportsui_all), picked == null && !ufcPicked, onLong = onArrange, onClick = onAll)
                sports.forEach { sp -> MuiSubTab(stringResource(sp.labelRes), picked == sp && !ufcPicked, onLong = { onHoldSport(sp) }) { onSport(sp) } }
                if (showUfc) MuiSubTab(UFC_NAME, ufcPicked, onLong = onHoldUfc, onClick = onUfc)
            }
        }
        }
    } }
}

/** Room around the names, so a highlighted one isn't cut off where the row slides. */
private val SPORTS_ROW_ROOM = 9.dp
private const val UFC_NAME = "UFC" // theme-check: ok: a name, the same in every language
/** UFC's key among the hidden sports (the others are kept by their enum name). */
private const val UFC_KEY = "@ufc"

/** Which sports the second line shows and in what order, kept on this device, and the menus that change it. */
internal class SportsRowState(private val ctx: android.content.Context) {
    private val prefs get() = ctx.getSharedPreferences("mui_order", android.content.Context.MODE_PRIVATE)
    private fun read(key: String) = prefs.getString(key, "").orEmpty().split(',').filter { it.isNotBlank() }
    private var order by mutableStateOf(read("sports"))
    private var hidden by mutableStateOf(read("hidden").toSet())

    /** The open menu: every sport on or off, or one sport's own (Move, Remove). */
    var arranging by mutableStateOf(false)
    var held by mutableStateOf<Sport?>(null)
    var heldUfc by mutableStateOf(false)
    var pickingDay by mutableStateOf(false)
    val menuOpen get() = pickingDay || arranging || held != null || heldUfc

    val showUfc get() = UFC_KEY !in hidden
    fun shows(sp: Sport) = sp.name !in hidden

    /** [active] with the hidden ones left out: your own order first, the region's for the rest. */
    fun shown(active: List<Sport>): List<Sport> =
        active.filter(::shows).sortedBy { sp -> order.indexOf(sp.name).let { if (it < 0) Int.MAX_VALUE else it } }

    fun move(sp: Sport, by: Int, active: List<Sport>) {
        val names = shown(active).mapTo(ArrayList()) { it.name }
        val from = names.indexOf(sp.name)
        val to = from + by
        if (from < 0 || to !in names.indices) return
        java.util.Collections.swap(names, from, to)
        order = names + active.map { it.name }.filter { it !in names }
        prefs.edit().putString("sports", order.joinToString(",")).apply()
    }

    fun toggle(sp: Sport) = toggle(sp.name)
    fun toggleUfc() = toggle(UFC_KEY)
    private fun toggle(key: String) {
        hidden = if (key in hidden) hidden - key else hidden + key
        prefs.edit().putString("hidden", hidden.joinToString(",")).apply()
    }
}

/** The menu open over the page, if any. [onGone]: that sport (null: UFC) was just taken out of the row. */
@Composable
internal fun MuiSportsRowMenus(
    state: SportsRowState, active: List<Sport>, day: Int, days: IntRange, dayName: @Composable (Int) -> String,
    onDay: (Int) -> Unit, onLeagueList: () -> Unit, onGone: (Sport?) -> Unit,
) {
    if (state.pickingDay) MuiMenu(
        title = stringResource(R.string.sports_pick_day), onClose = { state.pickingDay = false }, focusIndex = day - days.first,
        items = days.map { d -> MuiItem(dayName(d), selected = d == day) { state.pickingDay = false; onDay(d) } },
    )
    val removeHint = stringResource(R.string.sports_row_remove_hint, stringResource(R.string.sportsui_all))
    state.held?.let { sp ->
        val list = state.shown(active)
        val i = list.indexOf(sp)
        MuiReorderMenu(
            title = stringResource(sp.labelRes), subtitle = stringResource(R.string.mui_order_in_the_top_bar), backLabel = stringResource(R.string.mui_move_left), forwardLabel = stringResource(R.string.mui_move_right),
            canBack = i > 0, canForward = i in 0 until list.lastIndex,
            onMove = { state.move(sp, it, active) },
            onClose = { state.held = null },
            extra = listOf(MuiItem(stringResource(R.string.mui_remove_sport), hint = removeHint, icon = Icons.Filled.VisibilityOff) {
                state.toggle(sp); state.held = null; onGone(sp)
            }),
        )
    }
    if (state.heldUfc) MuiMenu(
        title = UFC_NAME, subtitle = removeHint, onClose = { state.heldUfc = false },
        items = listOf(
            MuiItem(stringResource(R.string.mui_remove_from_top_bar), icon = Icons.Filled.VisibilityOff) { state.toggleUfc(); state.heldUfc = false; onGone(null) },
            MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { state.heldUfc = false },
        ),
    )
    if (state.arranging) MuiMenu(
        title = stringResource(R.string.mui_top_bar), subtitle = if (com.nuvio.tv.mobile.keyHintsShown) stringResource(R.string.mui_top_bar_hint) else null,
        onClose = { state.arranging = false },
        items = buildList {
            add(MuiItem(stringResource(R.string.mfo_edit_league_list), icon = Icons.Filled.Check) { state.arranging = false; onLeagueList() })
            active.forEach { sp ->
                val on = state.shows(sp)
                add(MuiItem(stringResource(sp.labelRes), hint = inBar(on), selected = on, icon = sportVector(sp)) { state.toggle(sp); if (on) onGone(sp) })
            }
            val ufc = state.showUfc
            add(MuiItem(UFC_NAME, hint = inBar(ufc), selected = ufc, icon = Icons.Filled.SportsMma) { state.toggleUfc(); if (ufc) onGone(null) })
            add(MuiItem(stringResource(R.string.mui_done), icon = Icons.Filled.Check) { state.arranging = false })
        },
    )
}

@Composable
private fun inBar(on: Boolean) = stringResource(if (on) R.string.live_in_the_bar else R.string.live_not_in_the_bar)
