package com.nuvio.tv.launcher

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.record.LiveTvNotice
import com.nuvio.tv.ui.components.AppMoveState
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.navigation.Screen
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Holding OK on a page in the side menu (Home, Search, Live TV, ...) opens its menu: Move and Hide From
 * Menu, the same as Settings › Sidebar › Pages. Move works as on the Apps row: it picks the page
 * up, Up and Down carry it, and OK or Back puts it down. Pinned apps keep their own menu
 * ([LauncherSidebarAppMenu]), whose Move does the same here. Settings and the Live TV list's pages have
 * no menu. The side menus publish what they show ([publish]) so a step goes over pages that are hidden;
 * [SidebarPageMenu] (one hook in MainActivity) shows the menu and saves the order.
 */
object SidebarPageMenuRequest {
    private val _page = MutableStateFlow<String?>(null)
    val page = _page.asStateFlow()

    /** The ids of what the side menu shows, top to bottom (pages and pinned apps). */
    private val _shown = MutableStateFlow<List<String>>(emptyList())
    val shown = _shown.asStateFlow()

    /** What's being carried by Move: a page id or "app:<package>". */
    val move = AppMoveState()

    /** Saves one step of the carried entry (set by [SidebarPageMenu]). */
    var step: ((id: String, up: Boolean) -> Unit)? = null

    /** [open]: the side menu is showing; when it closes, whatever was carried is put down. */
    fun publish(items: List<DrawerItem>, open: Boolean = true) {
        val ids = items.mapNotNull { idOf(it) }
        if (ids != _shown.value) _shown.value = ids
        if (move.carrying == null) return
        // Closing the menu puts the page down, but only once it has been open with the page carried: the menu
        // dialog that chose Move can fold the side menu away for a moment.
        if (open) carriedInOpenMenu = true else if (carriedInOpenMenu) move.drop()
    }

    private var carriedInOpenMenu = false

    fun pickUp(id: String, context: android.content.Context) {
        close()
        carriedInOpenMenu = false
        move.pickUp(id)
        android.widget.Toast.makeText(context, com.nuvio.tv.mobile.touchHint(R.string.sidebar_page_move_hint, R.string.mobile_move_hint_touch), android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Whether [item] is the one being carried. */
    fun isCarried(item: DrawerItem?): Boolean = item != null && move.carrying != null && idOf(item) == move.carrying

    /**
     * The D-pad while something is carried: Up and Down step it, OK or Back puts it down, Left and Right do
     * nothing. Called from the top of the app (MainActivity), so it works wherever the focus is (the menu dialog
     * that chose Move can leave it elsewhere). True when the key was used.
     */
    fun handleKey(native: AndroidKeyEvent): Boolean {
        val id = move.carrying ?: return false
        val down = native.action == AndroidKeyEvent.ACTION_DOWN
        return when (native.keyCode) {
            AndroidKeyEvent.KEYCODE_DPAD_UP -> { if (down) step?.invoke(id, true); true }
            AndroidKeyEvent.KEYCODE_DPAD_DOWN -> { if (down) step?.invoke(id, false); true }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> true
            // Put it down as the Apps row does (a fresh press, so the press that chose Move doesn't count).
            AndroidKeyEvent.KEYCODE_DPAD_CENTER, AndroidKeyEvent.KEYCODE_ENTER, AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            AndroidKeyEvent.KEYCODE_BUTTON_A, AndroidKeyEvent.KEYCODE_BACK -> {
                if (down) { if (native.repeatCount == 0) move.arm() } else if (move.isArmed()) move.drop()
                true
            }
            else -> false
        }
    }

    fun close() { _page.value = null }

    /** What holding OK on [item] does, or null when it has no menu. */
    fun longClickFor(item: DrawerItem?): (() -> Unit)? {
        item ?: return null
        item.appPackage?.let { pkg -> return { LauncherSidebarAppMenuRequest.show(pkg) } }
        if (item.isChild || item.pinnedBottom) return null
        val id = PAGE_BY_ROUTE[item.route] ?: return null
        return { _page.value = id }
    }

    fun idOf(item: DrawerItem): String? = when {
        item.appPackage != null -> LauncherMenuOrder.appId(item.appPackage)
        item.isChild || item.pinnedBottom -> null
        else -> PAGE_BY_ROUTE[item.route]
    }

    private val PAGE_BY_ROUTE = mapOf(
        Screen.Home.route to SideMenuPages.HOME,
        Screen.Discover.route to SideMenuPages.DISCOVER,
        Screen.Search.route to SideMenuPages.SEARCH,
        Screen.Library.route to SideMenuPages.LIBRARY,
        Screen.Apps.route to SideMenuPages.APPS,
        Screen.Calendar.route to SideMenuPages.CALENDAR,
        Screen.LiveTv.route to SideMenuPages.LIVE_TV,
        Screen.Recordings.route to SideMenuPages.RECORDINGS,
        Screen.Sports.route to SideMenuPages.SPORTS,
        Screen.OnDemand.route to SideMenuPages.ON_DEMAND,
        Screen.DownloadsPage.route to SideMenuPages.DOWNLOADS,
        Screen.YouTube.route to SideMenuPages.YOUTUBE,
        Screen.Music.route to SideMenuPages.MUSIC,
        com.nuvio.tv.RADIO_MENU_ROUTE to SideMenuPages.RADIO,
    )
}

@Composable
fun SidebarPageMenu() {
    val requested by SidebarPageMenuRequest.page.collectAsState()
    val context = LocalContext.current
    val entry = remember { EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java) }
    val prefs = remember { entry.liveTvPreferences() }
    val sports = remember { entry.sportsRepository() }
    val layout = remember { entry.layoutPreferences() }
    val scope = rememberCoroutineScope()
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = LiveTvSettings())
    val sportsSettings by sports.settings.collectAsStateWithLifecycle()
    val pinnedPages = rememberPinnedPages()
    fun update(t: (LiveTvSettings) -> LiveTvSettings) = scope.launch { prefs.updateSettings(t) }

    val shown by SidebarPageMenuRequest.shown.collectAsState()

    /** Puts [id] just above (or below) the entry next to it in the menu, so hidden pages are stepped over. */
    fun move(id: String, up: Boolean) {
        val at = shown.indexOf(id)
        if (at < 0) return
        val neighbour = shown.getOrNull(if (up) at - 1 else at + 1) ?: return
        val order = LauncherMenuOrder.orderWithApps(s.sideMenuOrder, pinnedPages.pinned).toMutableList()
        if (id !in order || neighbour !in order) return
        order.remove(id)
        val n = order.indexOf(neighbour)
        order.add(if (up) n else n + 1, id)
        update { it.copy(sideMenuOrder = order.joinToString(",")) }
    }
    SideEffect { SidebarPageMenuRequest.step = ::move }

    val id = requested ?: return
    val name = when (id) {
        SideMenuPages.YOUTUBE -> com.nuvio.tv.NUTUBE_LABEL
        SideMenuPages.MUSIC -> stringResource(R.string.music_nav_label)
        SideMenuPages.RADIO -> stringResource(R.string.radio_nav_label)
        else -> SideMenuPages.NAMES[id] ?: id
    }

    fun setHidden(off: Boolean) = update {
        it.copy(sideMenuHidden = SideMenuPages.withHidden(it.sideMenuHidden, id, off))
    }

    fun hide() {
        when (id) {
            SideMenuPages.HOME -> {
                // Home can only leave the menu once the app opens on another page.
                if (com.nuvio.tv.livetv.startup.StartPage.routeFor(s, sportsSettings.showInSidebar) == null) {
                    LiveTvNotice.show(context.getString(R.string.iptv_side_menu_notice_pick_other_start))
                    return
                }
                setHidden(true)
            }
            SideMenuPages.DISCOVER -> scope.launch { layout.setDiscoverLocation(DiscoverLocation.IN_SEARCH) }
            SideMenuPages.CALENDAR -> update { it.copy(calendarInMenu = false) }
            SideMenuPages.LIVE_TV -> update { it.copy(showInSidebar = false) }
            SideMenuPages.SPORTS -> sports.updateSettings { it.copy(showInSidebar = false) }
            SideMenuPages.ON_DEMAND -> update { it.copy(onDemandInSidebar = false) }
            SideMenuPages.RECORDINGS -> update { it.copy(recordingsInSidebar = false) }
            else -> setHidden(true)
        }
        LiveTvNotice.show(context.getString(R.string.sidebar_page_hidden_notice, name))
    }

    val hideNote = when (id) {
        SideMenuPages.DISCOVER -> R.string.sidebar_page_hide_discover
        SideMenuPages.CALENDAR -> R.string.sidebar_page_hide_calendar
        SideMenuPages.LIVE_TV -> R.string.sidebar_page_hide_live_tv
        SideMenuPages.SPORTS -> R.string.sidebar_page_hide_sports
        SideMenuPages.ON_DEMAND -> R.string.sidebar_page_hide_on_demand
        SideMenuPages.RECORDINGS -> R.string.sidebar_page_hide_recordings
        SideMenuPages.DOWNLOADS -> R.string.sidebar_page_hide_downloads
        else -> R.string.sidebar_page_hide_default
    }

    NuvioMenuDialog(
        title = name,
        onDismiss = { SidebarPageMenuRequest.close() },
        onHome = { SidebarPageMenuRequest.close() }
    ) {
        NuvioMenuRow(
            stringResource(R.string.app_action_move),
            enabled = shown.size > 1,
            onClick = { SidebarPageMenuRequest.pickUp(id, context) }
        )
        NuvioMenuRow(
            stringResource(R.string.sidebar_page_hide),
            description = stringResource(hideNote),
            onClick = {
                SidebarPageMenuRequest.close()
                hide()
            }
        )
    }
}

/**
 * For a side-menu entry's modifier: while [item] is carried by Move it gets the moving outline (as an app
 * on the Apps row does). The keys are [SidebarPageMenuRequest.handleKey]'s.
 */
@Composable
fun sidebarCarried(item: DrawerItem?): Modifier {
    if (!SidebarPageMenuRequest.isCarried(item)) return Modifier
    return Modifier.border(
        com.nuvio.tv.ui.theme.NuvioStrokes.tokens.heavy,
        com.nuvio.tv.ui.theme.NuvioTheme.colors.Secondary,
        com.nuvio.tv.ui.theme.NuvioTheme.shapes.navItem
    )
}

/** After each step the carried entry gets the focus back (the menu redraws in its new order). */
@Composable
fun SidebarCarriedFocus(items: List<DrawerItem>, requesters: Map<String, androidx.compose.ui.focus.FocusRequester>) {
    val carrying = SidebarPageMenuRequest.move.carrying ?: return
    val route = items.firstOrNull { SidebarPageMenuRequest.idOf(it) == carrying }?.route ?: return
    androidx.compose.runtime.LaunchedEffect(carrying, items) {
        runCatching { requesters[route]?.requestFocus() }
    }
}
