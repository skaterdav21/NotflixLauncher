package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.calendar.refresh

/** One page's row in Menu & Features: a switch, or a choice when [value] is set. */
private data class PageRow(val title: String, val subtitle: String, val on: Boolean, val value: String? = null, val onClick: () -> Unit)

/**
 * Settings → Menu & Features: the one place that decides which pages are in the app (each
 * switch turns its whole feature on or off, not just its menu entry), their order in the side
 * menu, and the page the app opens on. Settings is always there, at the bottom.
 */
@Composable
fun SideMenuSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val musicLabel = stringResource(R.string.music_nav_label)
    val entry = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java) }
    val prefs = remember { entry.liveTvPreferences() }
    val sports = remember { entry.sportsRepository() }
    val calendar = remember { entry.liveCalendarRepository() }
    val layout = remember { entry.layoutPreferences() }
    val onDemand = remember { entry.onDemandRepository() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val sportsSettings by sports.settings.collectAsStateWithLifecycle()
    val follows by calendar.follows.collectAsStateWithLifecycle()
    val discover by layout.discoverLocation.collectAsStateWithLifecycle(initialValue = DiscoverLocation.IN_SEARCH)
    val onDemandHas by onDemand.hasContent.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }
    var dialog by remember { mutableStateOf<String?>(null) }

    val pinnedPages = com.nuvio.tv.launcher.rememberPinnedPages() // Pinned apps sit among the pages.
    val order = com.nuvio.tv.launcher.LauncherMenuOrder.orderWithApps(s.sideMenuOrder, pinnedPages.pinned)
    val hidden = SideMenuPages.hidden(s.sideMenuHidden)
    val startRoute = com.nuvio.tv.livetv.startup.StartPage.routeFor(s, sportsSettings.showInSidebar)
    fun move(id: String, by: Int) {
        val list = order.toMutableList()
        val i = list.indexOf(id)
        val j = i + by
        if (i < 0 || j !in list.indices) return
        list.removeAt(i)
        list.add(j, id)
        update { it.copy(sideMenuOrder = list.joinToString(",")) }
    }
    fun setHidden(id: String, off: Boolean) = update {
        val now = SideMenuPages.hidden(it.sideMenuHidden)
        it.copy(sideMenuHidden = (if (off) now + id else now - id).joinToString(","))
    }

    // What each page's row says and does.
    fun rowFor(id: String): PageRow = if (com.nuvio.tv.launcher.LauncherMenuOrder.isApp(id)) {
        PageRow(pinnedPages.name(id), "Pinned app. The pencil renames it in the menu.", true) { pinnedPages.unpin(id) }
    } else when (id) {
        SideMenuPages.HOME -> {
            val off = id in hidden && startRoute != null
            PageRow("Home", if (startRoute == null) "Continue Watching, new-episode cards and your rows. To take Home off the menu, open the app on another page first (above)."
                else "Continue Watching, new-episode cards and your rows. Off: Home leaves the menu, and anything that would go back to Home goes to the page the app opens on.",
                !off) {
                if (!off && startRoute == null) {
                    LiveTvNotice.show(context.getString(R.string.iptv_side_menu_notice_pick_other_start))
                    dialog = "start"
                } else setHidden(id, !off)
            }
        }
        SideMenuPages.SEARCH -> PageRow("Search", "Search movies, shows, channels and On Demand", id !in hidden) { setHidden(id, id !in hidden) }
        SideMenuPages.APPS -> PageRow("Apps", "Every app on this device. The Apps row on Home is placed in Reorder Home Catalogs", id !in hidden) { setHidden(id, id !in hidden) }
        SideMenuPages.LIBRARY -> PageRow("Library", "Your saved movies and shows", id !in hidden) { setHidden(id, id !in hidden) }
        SideMenuPages.DISCOVER -> PageRow(
            "Discover", "Browse by genre, network and more", discover != DiscoverLocation.OFF,
            value = when (discover) { DiscoverLocation.IN_SIDEBAR -> "In the menu"; DiscoverLocation.IN_SEARCH -> "Inside Search"; DiscoverLocation.OFF -> "Off" }
        ) { dialog = "discover" }
        SideMenuPages.CALENDAR -> {
            val mode = when { id in hidden -> "OFF"; s.calendarInMenu -> "ALWAYS"; else -> "BELL" }
            PageRow(
                "Calendar",
                when (mode) {
                    "OFF" -> "Off: no bells on show pages, no new-episode cards on Home"
                    "ALWAYS" -> "Release dates of your shows and movies, bells on show pages and new-episode cards on Home"
                    else -> "Shows up in the menu by itself once your shows (watch history, Library or a bell) have episodes coming"
                },
                mode != "OFF",
                value = when (mode) { "OFF" -> "Off"; "ALWAYS" -> "Always in the menu"; else -> "Automatic" }
            ) { dialog = "calendar" }
        }
        SideMenuPages.LIVE_TV -> PageRow("Live TV", "The guide, Recordings, the Live TV row on Home and channels in Search", s.showInSidebar) {
            update { it.copy(showInSidebar = !it.showInSidebar) }
        }
        SideMenuPages.SPORTS -> PageRow("Sports", "The Sports page, game reminders and scores on the info bar", sportsSettings.showInSidebar) {
            sports.updateSettings { it.copy(showInSidebar = !it.showInSidebar) }
        }
        SideMenuPages.ON_DEMAND -> {
            val mode = when { !s.onDemandEnabled -> "OFF"; s.onDemandInSidebar -> "ON"; else -> "NO_MENU" }
            PageRow(
                "On Demand",
                when {
                    mode == "OFF" -> "Off: no On Demand page, no On Demand in Search or in the stream list"
                    mode == "NO_MENU" -> "Not in the menu. Your provider's movies and series still show in Search and in the stream list"
                    onDemandHas -> "Your provider's movies and series: the page, in Search and in the stream list"
                    else -> "Your provider's movies and series. Shows up once they're imported (Settings → Live TV → On Demand)"
                },
                mode != "OFF",
                value = when (mode) { "OFF" -> "Off"; "NO_MENU" -> "Off the menu only"; else -> "On" }
            ) { dialog = "on_demand" }
        }
        SideMenuPages.RECORDINGS -> PageRow(
            "Recordings",
            if (s.recordingsInSidebar) "In the menu once anything is recorded or set to record. Always in Live TV too (● by the guide's ⚙)"
            else "Off the menu only: recording still works, and Recordings is always in Live TV (● by the guide's ⚙)",
            s.recordingsInSidebar
        ) { update { it.copy(recordingsInSidebar = !it.recordingsInSidebar) } }
        SideMenuPages.DOWNLOADS -> PageRow(
            "Downloads",
            if (id !in hidden) "In the menu once anything is downloaded. Always in On Demand and Library too"
            else "Off the menu only: downloads still work, and Downloads is always in On Demand and Library",
            id !in hidden
        ) { setHidden(id, id !in hidden) }
        SideMenuPages.YOUTUBE -> PageRow(
            "nuTube",
            "The nuTube YouTube section: Home, subscriptions, search, playlists and playback",
            id !in hidden
        ) { setHidden(id, id !in hidden) }
        SideMenuPages.MUSIC -> PageRow(
            musicLabel,
            "YouTube Music browsing, playback, lyrics, downloads, library and party",
            id !in hidden
        ) { setHidden(id, id !in hidden) }
        else -> PageRow(id, "", true) {}
    }

    val startChoices = buildList {
        add("HOME" to "Home")
        if (SideMenuPages.YOUTUBE !in hidden) add("YOUTUBE" to "nuTube")
        if (SideMenuPages.MUSIC !in hidden) add("MUSIC" to musicLabel)
        if (s.showInSidebar) add("LIVE_TV" to "Live TV")
        if (sportsSettings.showInSidebar) add("SPORTS" to "Sports")
        if (s.onDemandEnabled && s.onDemandInSidebar && onDemandHas) add("ON_DEMAND" to "On Demand")
        if (SideMenuPages.CALENDAR !in hidden) add("CALENDAR" to "Calendar")
        if (SideMenuPages.LIBRARY !in hidden) add("LIBRARY" to "Library")
        if (SideMenuPages.SEARCH !in hidden) add("SEARCH" to "Search")
    }
    val startLabel = if (startRoute == null) "Home" else startChoices.firstOrNull { it.first == s.openOn }?.second ?: "Home"

    val first = initialFocusRequester ?: remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(
            title = stringResource(R.string.iptv_side_menu_menu_features),
            subtitle = stringResource(R.string.iptv_side_menu_what_s_in_the_app_its_order_in)
        )
        LazyColumn(
            state = rememberSettingsSearchListState(),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            item(key = "start") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_when_the_app_starts)) {
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_settings_open_the_app_on),
                        subtitle = stringResource(R.string.iptv_side_menu_the_app_opens_straight_on_this_page_back),
                        value = startLabel,
                        onClick = { dialog = "start" },
                        modifier = Modifier.focusRequester(first)
                    )
                }
            }
            item(key = "pages") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_pages), subtitle = stringResource(R.string.iptv_side_menu_ok_turns_a_page_on_or_off_the)) {
                    order.forEachIndexed { index, id ->
                        val r = rowFor(id)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (r.value != null) {
                                SettingsActionRow(
                                    title = r.title,
                                    subtitle = r.subtitle,
                                    value = r.value,
                                    onClick = r.onClick,
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                SettingsToggleRow(
                                    title = r.title,
                                    subtitle = r.subtitle,
                                    checked = r.on,
                                    onToggle = r.onClick,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (com.nuvio.tv.launcher.LauncherMenuOrder.isApp(id)) com.nuvio.tv.launcher.MenuNameButton(id, pinnedPages) // Launcher
                            ArrowButton(up = true, enabled = index > 0) { move(id, -1) }
                            ArrowButton(up = false, enabled = index < order.lastIndex) { move(id, 1) }
                        }
                    }
                    SettingsToggleRow(
                        title = stringResource(R.string.iptv_gear_settings),
                        subtitle = stringResource(R.string.iptv_side_menu_off_settings_leaves_the_side_menu_the_gear),
                        checked = SideMenuPages.SETTINGS !in hidden,
                        onToggle = { setHidden(SideMenuPages.SETTINGS, SideMenuPages.SETTINGS !in hidden) }
                    )
                }
            }
            item(key = "look") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_how_the_menu_looks)) {
                    SettingsToggleRow(
                        title = stringResource(R.string.iptv_side_menu_line_above_live_tv),
                        subtitle = stringResource(R.string.iptv_side_menu_the_thin_line_between_nuvio_s_pages_and),
                        checked = s.sideMenuLine,
                        onToggle = { update { it.copy(sideMenuLine = !it.sideMenuLine) } }
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.iptv_side_menu_shrink_the_menu_to_fit),
                        subtitle = stringResource(R.string.iptv_side_menu_when_there_are_more_pages_than_fit_on),
                        checked = s.sideMenuFit,
                        onToggle = { update { it.copy(sideMenuFit = !it.sideMenuFit) } }
                    )
                }
            }
            item(key = "reset") {
                SettingsGroupCard {
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_put_back_the_usual_order),
                        subtitle = stringResource(R.string.iptv_side_menu_home_discover_search_library_calendar_live_tv_sports),
                        onClick = {
                            update { it.copy(sideMenuOrder = "") }
                            LiveTvNotice.show(context.getString(R.string.iptv_side_menu_notice_order_reset))
                        }
                    )
                }
            }
        }
    }

    when (dialog) {
        "start" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_settings_open_the_app_on),
            options = startChoices.map { SettingsPickerOption(it.first, it.second) },
            selectedValue = if (startRoute == null) "HOME" else s.openOn,
            onOptionSelected = { v ->
                update {
                    // Back to Home: Home goes back in the menu too.
                    if (v == "HOME") it.copy(openOn = v, sideMenuHidden = (SideMenuPages.hidden(it.sideMenuHidden) - SideMenuPages.HOME).joinToString(","))
                    else it.copy(openOn = v)
                }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        "discover" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_side_menu_discover),
            options = listOf(
                SettingsPickerOption(DiscoverLocation.IN_SIDEBAR, "In the menu", "Its own page in the side menu"),
                SettingsPickerOption(DiscoverLocation.IN_SEARCH, "Inside Search", "A tab on the Search page"),
                SettingsPickerOption(DiscoverLocation.OFF, "Off", null)
            ),
            selectedValue = discover,
            onOptionSelected = { v -> scope.launch { layout.setDiscoverLocation(v) }; dialog = null },
            onDismiss = { dialog = null }
        )
        "on_demand" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_settings_on_demand),
            options = listOf(
                SettingsPickerOption("ON", "On", "In the menu, in Search and in the stream list"),
                SettingsPickerOption("NO_MENU", "Off the menu only", "No page in the menu; still in Search and in the stream list"),
                SettingsPickerOption("OFF", "Off", "Nowhere: no page, no Search results, not in the stream list")
            ),
            selectedValue = when { !s.onDemandEnabled -> "OFF"; s.onDemandInSidebar -> "ON"; else -> "NO_MENU" },
            onOptionSelected = { v ->
                update { it.copy(onDemandEnabled = v != "OFF", onDemandInSidebar = v == "ON") }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
        "calendar" -> SettingsSingleChoiceDialog(
            title = stringResource(R.string.iptv_settings_sync_calendar),
            options = listOf(
                SettingsPickerOption("BELL", "Automatic", "In the menu once your shows have episodes coming"),
                SettingsPickerOption("ALWAYS", "Always in the menu", "Including Airing Today, before you follow anything"),
                SettingsPickerOption("OFF", "Off", "No Calendar, no bells, no new-episode cards on Home")
            ),
            selectedValue = when { SideMenuPages.CALENDAR in hidden -> "OFF"; s.calendarInMenu -> "ALWAYS"; else -> "BELL" },
            onOptionSelected = { v ->
                update {
                    val h = SideMenuPages.hidden(it.sideMenuHidden)
                    it.copy(
                        calendarInMenu = v == "ALWAYS",
                        sideMenuHidden = (if (v == "OFF") h + SideMenuPages.CALENDAR else h - SideMenuPages.CALENDAR).joinToString(",")
                    )
                }
                dialog = null
            },
            onDismiss = { dialog = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArrowButton(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused, Color.White.copy(alpha = 0.08f))
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .size(46.dp)
            .clip(shape)
            .background(colors.background)
            .border(if (focused) 2.dp else 0.dp, colors.border, shape)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        androidx.tv.material3.Icon(
            if (up) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = androidx.compose.ui.res.stringResource(if (up) com.nuvio.tv.R.string.iptv_settings_move_up else com.nuvio.tv.R.string.iptv_settings_move_down),
            tint = focusedTextColor(focused).copy(alpha = if (enabled) 1f else 0.3f),
            modifier = Modifier.size(22.dp)
        )
    }
}

/** Settings → Calendar. */
@Composable
fun CalendarSettingsContent(initialFocusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    val entry = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java) }
    val prefs = remember { entry.liveTvPreferences() }
    val calendar = remember { entry.liveCalendarRepository() }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val follows by calendar.follows.collectAsStateWithLifecycle()
    val hiddenShows by calendar.hiddenShows.collectAsStateWithLifecycle()
    val state by calendar.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }
    val countries = listOf(
        "US" to "United States", "CA" to "Canada", "GB" to "United Kingdom", "IE" to "Ireland", "AU" to "Australia",
        "NZ" to "New Zealand", "DE" to "Germany", "FR" to "France", "ES" to "Spain", "IT" to "Italy", "NL" to "Netherlands",
        "BE" to "Belgium", "SE" to "Sweden", "NO" to "Norway", "DK" to "Denmark", "FI" to "Finland", "BR" to "Brazil",
        "MX" to "Mexico", "AR" to "Argentina", "IN" to "India", "JP" to "Japan", "KR" to "South Korea", "ZA" to "South Africa"
    )
    val first = initialFocusRequester ?: remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        SettingsDetailHeader(
            title = stringResource(R.string.iptv_settings_sync_calendar),
            subtitle = stringResource(R.string.iptv_side_menu_when_your_shows_new_episodes_and_your_movies)
        )
        LazyColumn(
            state = rememberSettingsSearchListState(),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
        ) {
            item(key = "home") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_on_home)) {
                    SettingsToggleRow(
                        "New Episode Cards",
                        "A card in Continue Watching when a new episode of a show whose bell you rang is out. OK finds its sources.",
                        s.calendarNewEpisodeCards,
                        { update { it.copy(calendarNewEpisodeCards = !it.calendarNewEpisodeCards) } },
                        modifier = Modifier.focusRequester(first)
                    )
                    SettingsToggleRow(
                        "Your Shows in the Upcoming Row",
                        "The next episodes of your shows in the coming week, in Home's Upcoming row",
                        s.calendarUpcomingRow,
                        { update { it.copy(calendarUpcomingRow = !it.calendarUpcomingRow) } }
                    )
                }
            }
            item(key = "page") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_the_calendar)) {
                    SettingsToggleRow(
                        "Games for Teams You Follow",
                        "Your Sports teams' games, with the channel showing them (not whole leagues). Scores follow Hide Scores in Sports settings",
                        s.calendarSports,
                        { update { it.copy(calendarSports = !it.calendarSports) } }
                    )
                    SettingsToggleRow(
                        "Hide Spoilers",
                        "Episodes past the next one you'd watch don't show their titles or pictures",
                        s.calendarHideSpoilers,
                        { update { it.copy(calendarHideSpoilers = !it.calendarHideSpoilers) } }
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_opens_in),
                        subtitle = stringResource(R.string.iptv_side_menu_the_list_by_day_a_week_or_a),
                        value = when (s.calendarView) { "MONTH" -> "Month"; "WEEK" -> "Week"; else -> "Agenda" },
                        onClick = {
                            update {
                                it.copy(calendarView = when (it.calendarView) { "MONTH" -> "LIST"; "WEEK" -> "MONTH"; else -> "WEEK" })
                            }
                        }
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_picking_an_episode_in_your_guide),
                        subtitle = stringResource(R.string.iptv_side_menu_ok_on_an_episode_that_s_in_your),
                        value = if (s.calendarOkAction == "PAGE") "Show page" else "Live TV options",
                        onClick = { update { it.copy(calendarOkAction = if (it.calendarOkAction == "PAGE") "LIVE" else "PAGE") } }
                    )
                    var savedOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_saved_channels),
                        subtitle = stringResource(R.string.iptv_side_menu_channels_you_told_the_calendar_to_use_for),
                        value = "Open",
                        onClick = { savedOpen = true }
                    )
                    if (savedOpen) com.nuvio.tv.livetv.calendar.CalendarSavedChannelsDialog(onDismiss = { savedOpen = false })
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_your_country),
                        subtitle = stringResource(R.string.iptv_side_menu_for_airing_today_and_movie_release_dates),
                        value = countries.firstOrNull { it.first == s.calendarCountry }?.second ?: s.calendarCountry,
                        onClick = {
                            val i = countries.indexOfFirst { it.first == s.calendarCountry }
                            update { it.copy(calendarCountry = countries[(i + 1) % countries.size].first) }
                        }
                    )
                    SettingsToggleRow(
                        "Airing Today: Leave Out News and Talk Shows",
                        "Also sports and panel shows",
                        s.calendarSkipNewsTalk,
                        { update { it.copy(calendarSkipNewsTalk = !it.calendarSkipNewsTalk) } }
                    )
                }
            }
            item(key = "data") {
                SettingsGroupCard(title = stringResource(R.string.iptv_side_menu_your_shows)) {
                    SettingsActionRow(
                        title = stringResource(R.string.iptv_side_menu_look_up_all_shows_again),
                        subtitle = if (state.loading) "Looking up…" else
                            "${state.showCount} shows and movies on your Calendar · ${follows.size} bell${if (follows.size == 1) "" else "s"} rung" +
                                if (hiddenShows.isNotEmpty()) " · ${hiddenShows.size} hidden" else "",
                        onClick = {
                            calendar.refresh(force = true)
                            LiveTvNotice.show(context.getString(R.string.iptv_side_menu_notice_shows_again))
                        }
                    )
                }
            }
        }
    }
}
