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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.tv.material3.Text
import com.nuvio.tv.DrawerItem
import com.nuvio.tv.ui.components.GlobalStatsOverlay
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.theme.NuvioTheme

/** Every page the menu shows, as the mobile view can list them (no groups, children, apps, or the Apps page). */
private fun pageItems(all: List<DrawerItem>): List<DrawerItem> =
    all.filter { !it.isGroup && !it.isChild && it.appPackage == null && it.route != com.nuvio.tv.ui.navigation.Screen.Apps.route }

/** The bar shows the three main pages (the official mobile layout); everything else goes in the More list. */
private val mainRoutes = listOf(
    com.nuvio.tv.ui.navigation.Screen.Home.route,
    com.nuvio.tv.ui.navigation.Screen.Search.route,
    com.nuvio.tv.ui.navigation.Screen.Library.route,
    com.nuvio.tv.ui.navigation.Screen.LiveTv.route, // the sixth icon, after Library
)

private fun barItems(pages: List<DrawerItem>): List<DrawerItem> =
    mainRoutes.mapNotNull { r -> pages.firstOrNull { it.route == r } }

private fun morePages(pages: List<DrawerItem>): List<DrawerItem> {
    val bar = barItems(pages)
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
    // The phone has no gear on Home, so Settings stays reachable even if it was taken off the menu.
    val settingsLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.nav_settings)
    val items = if (drawerItems.any { it.route == com.nuvio.tv.ui.navigation.Screen.Settings.route }) drawerItems else
        drawerItems + DrawerItem(
            route = com.nuvio.tv.ui.navigation.Screen.Settings.route,
            label = settingsLabel,
            iconRes = com.nuvio.tv.R.raw.sidebar_settings,
            pinnedBottom = true,
        )
    var showMore by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (showMore) {
        MobileMoreSheet(
            pages = morePages(pageItems(items)),
            selectedRoute = selectedDrawerRoute,
            onSelect = { showMore = false; onSelect(it) },
            onDismiss = { showMore = false },
        )
    }
    Column(Modifier.fillMaxSize()) {
        // Search draws its field at the very top; keep it below the status bar (Home draws behind it on purpose).
        val baseRoute = currentRoute?.substringBefore('?')
        val liveFullNow by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
        val padTop = !liveFullNow && (currentRoute == com.nuvio.tv.ui.navigation.Screen.Search.route || (baseRoute != null && (baseRoute in routesNeedingBack || baseRoute in routesBelowStatusBar)))
        // Eased, so switching tabs slides the page under/out of the status bar instead of jumping.
        val topInset = androidx.compose.foundation.layout.WindowInsets.Companion.statusBars.asPaddingValues().calculateTopPadding()
        val animTop by androidx.compose.animation.core.animateDpAsState(if (padTop) topInset else 0.dp, androidx.compose.animation.core.tween(300), label = "mobileTopInset")
        val insets = Modifier.padding(top = animTop)
        Box(Modifier.weight(1f).fillMaxWidth().then(insets)) {
            NuvioNavHost(
                navController = navController,
                startDestination = startDestination,
                hideBuiltInHeaders = hideBuiltInHeaders,
                discoverIsRoot = com.nuvio.tv.ui.navigation.Screen.Discover.route in rootRoutes,
            )
            GlobalStatsOverlay()
            if (currentRoute != null && currentRoute.substringBefore('?') in routesNeedingBack) {
                Box(
                    Modifier.align(Alignment.TopStart).then(if (padTop) Modifier else Modifier.statusBarsPadding()).padding(8.dp).size(44.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable(role = Role.Button) { navController.popBackStack() },
                    contentAlignment = Alignment.Center,
                ) { Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
            }
        }
        val liveFull by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
        if (currentRoute in rootRoutes && !liveFull) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(NuvioTheme.colors.BackgroundElevated)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val pages = pageItems(items)
                val inBar = barItems(pages)
                val more = morePages(pages)
                inBar.forEach { item ->
                    MobileBarButton(item, selected = selectedDrawerRoute == item.route, onClick = { onSelect(item) })
                }
                if (more.isNotEmpty()) {
                    MobileMoreButton(
                        selected = more.any { it.route == selectedDrawerRoute },
                        onClick = { showMore = true },
                    )
                }
                // The profile picture opens Settings, like the official mobile app.
                val settingsItem = items.firstOrNull { it.route == com.nuvio.tv.ui.navigation.Screen.Settings.route }
                if (settingsItem != null) {
                    MobileProfileButton(
                        profile = activeProfile,
                        selected = selectedDrawerRoute == settingsItem.route,
                        onClick = { onSelect(settingsItem) },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.MobileBarButton(item: DrawerItem, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextSecondary
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val painter = item.icon?.let { rememberVectorPainter(it) } ?: item.iconRes?.let { com.nuvio.tv.ui.util.rememberRawSvgPainter(it) }
        if (painter != null) Icon(painter, contentDescription = item.label, tint = tint)
    }
}

@Composable
private fun RowScope.MobileProfileButton(profile: com.nuvio.tv.domain.model.UserProfile?, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        com.nuvio.tv.ui.components.ProfileAvatarCircle(
            name = profile?.name ?: "?",
            colorHex = profile?.avatarColorHex ?: "#1E88E5",
            size = 36.dp,
            isSelected = selected,
            avatarImageUrl = profile?.avatarUrl,
        )
    }
}

@Composable
private fun RowScope.MobileMoreButton(selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.Menu, contentDescription = "More", tint = tint)
    }
}

/** The full list of pages, opened from the More button. */
@Composable
private fun MobileMoreSheet(pages: List<DrawerItem>, selectedRoute: String?, onSelect: (DrawerItem) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(NuvioTheme.colors.BackgroundElevated, androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                .padding(vertical = 8.dp)
                .androidx_verticalScroll(),
        ) {
            pages.forEach { item ->
                val selected = item.route == selectedRoute
                val tint = if (selected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onSelect(item) }
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val painter = item.icon?.let { rememberVectorPainter(it) } ?: item.iconRes?.let { com.nuvio.tv.ui.util.rememberRawSvgPainter(it) }
                    if (painter != null) Icon(painter, contentDescription = null, tint = tint, modifier = Modifier.padding(end = 16.dp))
                    Text(item.label, color = tint, fontSize = 17.sp)
                }
            }
        }
    }
}

@Composable
private fun Modifier.androidx_verticalScroll(): Modifier =
    this.verticalScroll(androidx.compose.foundation.rememberScrollState())

/** Pages pushed from a menu that have no back button of their own; the phone floats one over their top-left corner. */
private val routesNeedingBack = setOf(
    "live_tv_settings", "recordings", "tmdb_settings", "theme_settings", "playback_settings", "about",
    "supporters_contributors", "licenses_attributions", "addon_manager", "catalog_order", "plugins", "layout_selection",
    "layout_settings", "account", "manage_profiles", "auth_sign_in", "auth_qr_sign_in", "sync_code_generate",
    "sync_code_claim", "collections", "collection_editor", "trakt", "watch_party", "on_demand",
)

/** Pages whose TV layout starts at the very top of the screen; the phone keeps them below the status bar. */
private val routesBelowStatusBar = setOf("live_tv", "music", "youtube", "sports", "live_tv_settings", "calendar")
