package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme

/** Every page the menu shows, as the mobile view can list them (no groups, children, apps, or the Apps page). */
private fun pageItems(all: List<DrawerItem>): List<DrawerItem> =
    all.filter { !it.isGroup && !it.isChild && it.appPackage == null && it.route != com.nuvio.tv.ui.navigation.Screen.Apps.route }

/** How many pages the bar has beside More: any more and their names don't fit under them. */
private const val BAR_PAGES = 4

/** The bar shows the first [BAR_PAGES] of these that are on the menu; everything else goes in the More list. */
private val mainRoutes = listOf(
    com.nuvio.tv.ui.navigation.Screen.Home.route,
    com.nuvio.tv.ui.navigation.Screen.Search.route,
    com.nuvio.tv.ui.navigation.Screen.Library.route,
    com.nuvio.tv.ui.navigation.Screen.LiveTv.route,
    com.nuvio.tv.ui.navigation.Screen.YouTube.route,
    com.nuvio.tv.ui.navigation.Screen.Sports.route,
    com.nuvio.tv.ui.navigation.Screen.Music.route,
    com.nuvio.tv.ui.navigation.Screen.Calendar.route,
)

/** [ownOrder]: the phone has its own menu ([PhoneOwnMenu]), so the bar is its first pages in the order chosen there. */
private fun barItems(pages: List<DrawerItem>, ownOrder: Boolean): List<DrawerItem> =
    (if (ownOrder) pages.filter { it.route != com.nuvio.tv.ui.navigation.Screen.Settings.route } else mainRoutes.mapNotNull { r -> pages.firstOrNull { it.route == r } }).take(BAR_PAGES)

private fun morePages(pages: List<DrawerItem>, ownOrder: Boolean): List<DrawerItem> {
    val bar = barItems(pages, ownOrder)
    return pages.filter { it !in bar && it.route != com.nuvio.tv.ui.navigation.Screen.Settings.route }
}

/** The phone's replacement for the side menu: the same pages in a bottom bar, with the NavHost above it. */
@Composable
fun MobileScaffold(
    navController: NavHostController,
    startDestination: String,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    hideBuiltInHeaders: Boolean,
    onSelect: (DrawerItem) -> Unit,
    activeProfile: com.nuvio.tv.domain.model.UserProfile? = null,
) {
    // The mobile view hides the Apps row; tell Home to re-read it when this view comes and goes (rotation).
    androidx.compose.runtime.DisposableEffect(Unit) {
        MobileMode.scaffoldShown = true
        com.nuvio.tv.core.apps.AppsRowVisibility.refresh()
        onDispose {
            MobileMode.scaffoldShown = false
            com.nuvio.tv.core.apps.AppsRowVisibility.refresh()
        }
    }
    // A phone shows its status bar, as phone apps do (the TV theme hides it; it came back anyway after a landscape
    // video, or with a swipe, over the pages' top buttons). Full-screen players still hide it while they play.
    val statusActivity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    androidx.compose.runtime.LaunchedEffect(statusActivity) {
        val window = statusActivity?.window ?: return@LaunchedEffect
        // The TV theme is full screen. Left on, Android could keep the page below the status bar and tell it there was
        // no navigation bar (seen on a first start after an install).
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            .show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
    }
    // The phone has no gear on Home, so Settings stays reachable even if it was taken off the menu.
    val settingsLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_settings)
    val items = if (drawerItems.any { it.route == com.nuvio.tv.ui.navigation.Screen.Settings.route }) drawerItems else
        drawerItems + DrawerItem(
            route = com.nuvio.tv.ui.navigation.Screen.Settings.route,
            label = settingsLabel,
            iconRes = com.nuvio.tv.R.raw.sidebar_settings,
            pinnedBottom = true,
        )
    // A page opened from a menu page (a title, Discover from Search) belongs to it: that button stays lit.
    var lastMenuRoute by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(currentRoute, selectedDrawerRoute) { if (currentRoute in rootRoutes) lastMenuRoute = selectedDrawerRoute }
    val litRoute = selectedDrawerRoute ?: lastMenuRoute
    val ownMenus by PhoneOwnMenu.state.collectAsState()
    val ownOrder = com.nuvio.tv.core.profile.ActiveProfile.id in ownMenus
    var showMore by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val pages = pageItems(items)
    val more = morePages(pages, ownOrder)
    val settingsItem = items.firstOrNull { it.route == com.nuvio.tv.ui.navigation.Screen.Settings.route }
    if (showMore) {
        MobileMoreSheet(
            pages = more,
            settings = settingsItem,
            profile = activeProfile,
            selectedRoute = litRoute,
            onSelect = { showMore = false; onSelect(it) },
            onDismiss = { showMore = false },
        )
    }
    // The bar's own height, once drawn; before that, what it will be.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val navigationRoom = androidx.compose.foundation.layout.WindowInsets.Companion.navigationBars.asPaddingValues().calculateBottomPadding()
    var barHeight by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(BAR_HEIGHT + navigationRoom) }
    Box(Modifier.fillMaxSize()) {
        val baseRoute = currentRoute?.substringBefore('?')
        val liveFullNow by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
        val topInset = androidx.compose.foundation.layout.WindowInsets.Companion.statusBars.asPaddingValues().calculateTopPadding()
        Box(Modifier.fillMaxSize()) {
            // Each page keeps clear of the bar and the clock itself (mobilePage), so it doesn't change size as the bar goes.
            androidx.compose.runtime.CompositionLocalProvider(
                LocalMobileBarRoom provides MobileBarRoom(if (liveFullNow) 0.dp else barHeight, topInset, liveFullNow)
            ) {
                AppPages(
                    navController = navController,
                    startDestination = startDestination,
                    hideBuiltInHeaders = hideBuiltInHeaders,
                    discoverInMenu = drawerItems.any { it.route == com.nuvio.tv.ui.navigation.Screen.Discover.route },
                )
            }
            // A title's page is drawn behind the clock and scrolls under it: a dark fade keeps the two apart.
            if (baseRoute?.substringBefore('/') == "detail" && !liveFullNow) Box(
                Modifier.fillMaxWidth().height(topInset * 1.6f).background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(com.nuvio.tv.ui.theme.NuvioTheme.colors.Background.let { listOf(it.copy(alpha = 0.9f), it.copy(alpha = 0.7f), it.copy(alpha = 0f)) })
                )
            )
        }
        if (!liveFullNow) androidx.compose.animation.AnimatedVisibility(
            visible = hasBottomBar(currentRoute),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(com.nuvio.tv.ui.theme.NuvioMotion.mediumTween()),
            exit = androidx.compose.animation.fadeOut(com.nuvio.tv.ui.theme.NuvioMotion.mediumTween()), // With the page it belongs to
        ) {
            MobileBottomBar(
                pages = barItems(pages, ownOrder), selectedRoute = litRoute, moreSelected = litRoute == settingsItem?.route || more.any { it.route == litRoute },
                onSelect = onSelect, onMore = { showMore = true }, modifier = Modifier.onSizeChanged { barHeight = with(density) { it.height.toDp() } }
            )
        }
    }
}

/** The bar at the bottom of a phone: [pages], then More, each with its name. */
@Composable
internal fun MobileBottomBar(pages: List<DrawerItem>, selectedRoute: String?, moreSelected: Boolean, onSelect: (DrawerItem) -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .skinPanel(androidx.compose.ui.graphics.RectangleShape, border = null, kind = SkinPanelKind.IN_PAGE)
            .navigationBarsPadding(),
    ) {
        pages.forEach { item ->
            val selected = selectedRoute == item.route
            MobileBarButton(item.painter(), item.label, selected, Modifier.selectable(selected, role = Role.Tab) { onSelect(item) })
        }
        MobileBarButton(rememberVectorPainter(Icons.Default.Menu), androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.mobile_more), moreSelected, Modifier.clickable(role = Role.Button, onClick = onMore))
    }
}

/** The height of the bar's buttons. */
private val BAR_HEIGHT = 56.dp

/** One of the bar's buttons: its icon with its name under it, in the theme's accent for the page that is open. */
@Composable
private fun RowScope.MobileBarButton(icon: Painter?, label: String, selected: Boolean, press: Modifier) {
    val tint = if (selected) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = BAR_HEIGHT)
            .then(press)
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(NuvioTheme.spacing.xl))
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis) // Live TV is three words in Russian
    }
}

@Composable
private fun DrawerItem.painter(): Painter? = icon?.let { rememberVectorPainter(it) } ?: iconRes?.let { com.nuvio.tv.ui.util.rememberRawSvgPainter(it) }

/** What the More button opens: who is watching, which opens [settings], and the pages that aren't in the bar. */
@Composable
internal fun MobileMoreSheet(
    pages: List<DrawerItem>,
    settings: DrawerItem?,
    profile: com.nuvio.tv.domain.model.UserProfile?,
    selectedRoute: String?,
    onSelect: (DrawerItem) -> Unit,
    onDismiss: () -> Unit,
) {
    MobileSheet(onDismiss) { close ->
        if (settings != null) {
            MobileSheetRow(settings.label, selected = settings.route == selectedRoute, above = profile?.name, onClick = { close { onSelect(settings) } }) {
                if (profile != null) com.nuvio.tv.ui.components.ProfileAvatarCircle(
                    name = profile.name, colorHex = profile.avatarColorHex, size = 40.dp, avatarImageUrl = profile.avatarUrl,
                ) else settings.painter()?.let { Icon(it, contentDescription = null, tint = NuvioTheme.colors.TextSecondary) }
            }
            if (pages.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.xl, vertical = NuvioTheme.spacing.xs).height(NuvioTheme.spacing.hairline).background(NuvioTheme.colors.Border))
        }
        pages.forEach { item ->
            val selected = item.route == selectedRoute
            MobileSheetRow(item.label, selected, onClick = { close { onSelect(item) } }) {
                item.painter()?.let { Icon(it, contentDescription = null, tint = if (selected) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary) }
            }
        }
    }
}

/** Pages that play full screen, sideways on a phone ([MobileMode.hold]). */
internal val routesHoldingLandscape = setOf("player", "live_tv_player", "live_tv_multiview", "sports_multiview")

/**
 * Pages drawn behind the status bar on purpose: Home's hero, a title's backdrop, the players, the profile picker.
 * Every other page sits below it; listing the pages that needed it missed Library, Apps, Settings and more.
 */
internal val routesBehindStatusBar = setOf(
    "home", "detail", "player", "live_tv_player", "live_tv_multiview", "sports_multiview", "profile_selection",
)
