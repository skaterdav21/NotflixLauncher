package com.nuvio.tv

import com.nuvio.tv.ui.appearance.PresentationShell
import com.nuvio.tv.ui.components.listEdgeFade
import com.nuvio.tv.livetv.home.LiveTvHomeDrawer
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import com.nuvio.tv.livetv.ui.shrinkToFit
import com.nuvio.tv.livetv.ui.sideMenuArrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.rememberDrawerState
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.navigation.PAGE_START_MARGIN
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioStrokes
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinNavContent
import com.nuvio.tv.ui.components.skinNavFill
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.accentBrush
import com.nuvio.tv.ui.util.rememberDrawerItemFocusRequesters

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun rememberLegacySidebarShell(
    contentFocusRequester: FocusRequester,
    longPressBackHeld: MutableState<Boolean>,
    navController: NavHostController,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    sidebarCollapsed: Boolean,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit,
    launcherMode: () -> Boolean = { false },
    onToggleLiveTvGroup: () -> Unit = {},
    onSidebarExpandedChange: (Boolean) -> Unit = {}
): PresentationShell {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerItemFocusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
    // Side-menu Move (hold OK on a page): what's shown, and the carried page keeps the focus.
    androidx.compose.runtime.SideEffect { com.nuvio.tv.launcher.SidebarPageMenuRequest.publish(drawerItems, drawerState.currentValue == DrawerValue.Open) }
    com.nuvio.tv.launcher.SidebarCarriedFocus(drawerItems, drawerItemFocusRequesters)
    // The menu stays open while a page is carried (the dialog that chose Move can close it).
    val sidebarCarrying = com.nuvio.tv.launcher.SidebarPageMenuRequest.move.carrying
    LaunchedEffect(sidebarCarrying) { if (sidebarCarrying != null) drawerState.setValue(DrawerValue.Open) }
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    // Live TV fork: full screen now happens inside the Live TV screen (one video view that just
    // grows), which is one of the menu's pages, so the menu has to step aside for it.
    val liveTvFullscreen by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
    val showSidebar = currentRoute in rootRoutes && !liveTvFullscreen &&
        !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
    val sidebarTokens = NuvioComponents.tokens.sidebar
    val legacySidebarPresence by animateFloatAsState(
        targetValue = if (showSidebar) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (showSidebar) NuvioMotion.tokens.durations.medium else 520,
            easing = FastOutSlowInEasing
        ),
        label = "legacySidebarPresence" // theme-check: ok: animation debug label
    )
    val closedDrawerWidth = if (sidebarCollapsed) NuvioTheme.spacing.none else classicSidebarWidth()
    val pill = NuvioTheme.skin.sideMenuPill
    // Against the edge, the closed menu is only as wide as its entries and an even margin, so the icons stand in its middle.
    val itemInset = if (pill) SIDE_PILL_INSET else SIDE_BAR_INSET
    val openDrawerWidth = if (pill) sidebarTokens.legacyExpandedWidth + SIDE_PILL_MARGIN else sidebarTokens.itemWidth + itemInset * 2
    val openDrawerItemWidth = if (pill) openDrawerWidth - SIDE_PILL_MARGIN - itemInset * 2 else sidebarTokens.itemWidth

    val focusManager = LocalFocusManager.current
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    var pendingContentFocusTransfer by remember { mutableStateOf(false) }
    var pendingSidebarFocusRequest by remember { mutableStateOf(false) }
    var drawerHasFocus by remember { mutableStateOf(false) }
    // Bumped on every key event the drawer sees so the auto-collapse timer
    // resets while the user navigates between drawer items.
    var legacyDrawerInteractionVersion by remember { mutableStateOf(0) }

    LaunchedEffect(currentRoute) {
        longPressBackHeld.value = false
        drawerState.setValue(DrawerValue.Closed)
    }

    BackHandler(
        enabled = currentRoute in rootRoutes &&
            currentRoute != Screen.Music.route && // Music handles its own Back
            drawerState.currentValue == DrawerValue.Closed
    ) {
        pendingSidebarFocusRequest = true
        drawerState.setValue(DrawerValue.Open)
    }

    BackHandler(enabled = currentRoute in rootRoutes && drawerState.currentValue == DrawerValue.Open) {
        if (longPressBackHeld.value) return@BackHandler
        if (launcherMode()) {
            // As the Home app, Back must never leave: the sidebar closes back onto the page it opened from.
            pendingContentFocusTransfer = true
            drawerState.setValue(DrawerValue.Closed)
        } else {
            onExitApp()
        }
    }

    LaunchedEffect(drawerState.currentValue) {
        onSidebarExpandedChange(drawerState.currentValue == DrawerValue.Open)
    }

    // Back with the menu open closes it onto the page underneath. Composed only while it is open, so its
    // callback is the newest and runs before the pages' own and the back stack's, which went Home.
    if (launcherMode() && drawerState.currentValue == DrawerValue.Open && currentRoute in rootRoutes) {
        BackHandler {
            if (longPressBackHeld.value) return@BackHandler
            // In the Live TV list, Back returns to the main menu first.
            if (drawerItems.any { it.isGroup && it.groupOpen }) { onToggleLiveTvGroup(); return@BackHandler }
            pendingContentFocusTransfer = true
            drawerState.setValue(DrawerValue.Closed)
        }
    }

    // Live TV fork: Back in the Live TV list returns to the main menu.
    val liveTvListShowing = drawerItems.any { it.isGroup && it.groupOpen }
    BackHandler(enabled = currentRoute in rootRoutes && drawerState.currentValue == DrawerValue.Open && liveTvListShowing) {
        if (longPressBackHeld.value) return@BackHandler
        onToggleLiveTvGroup()
    }
    // Live TV fork: opening the Live TV list puts the highlight on its first page (or the one
    // you're on).
    var pendingLiveTvListFocus by remember { mutableStateOf(false) }
    LaunchedEffect(drawerItems, pendingLiveTvListFocus) {
        if (!pendingLiveTvListFocus) return@LaunchedEffect
        val pages = drawerItems.filter { it.isChild }
        if (pages.isEmpty()) return@LaunchedEffect
        val target = pages.firstOrNull { it.route == selectedDrawerRoute } ?: pages.first()
        repeat(2) { withFrameNanos { } }
        runCatching { drawerItemFocusRequesters[target.route]?.requestFocus() }
        pendingLiveTvListFocus = false
    }

    LaunchedEffect(drawerState.currentValue, pendingContentFocusTransfer) {
        if (!pendingContentFocusTransfer || drawerState.currentValue != DrawerValue.Closed) {
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        // Opened from Home's Live TV row: back to it, else to the row the page was on.
        if (!LiveTvHomeDrawer.focusIfOpen()) runCatching { contentFocusRequester.requestFocus() }
        pendingContentFocusTransfer = false
    }

    LaunchedEffect(drawerState.currentValue, selectedDrawerRoute, showSidebar, pendingSidebarFocusRequest) {
        if (!showSidebar || !pendingSidebarFocusRequest || drawerState.currentValue != DrawerValue.Open) {
            return@LaunchedEffect
        }
        val targetRoute = selectedDrawerRoute ?: drawerItems.firstOrNull()?.route ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        val requester = drawerItemFocusRequesters[targetRoute] ?: run {
            pendingSidebarFocusRequest = false
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
        pendingSidebarFocusRequest = false
    }

    SidebarFocusRecoveryEffect(
        drawerItems = drawerItems,
        selectedDrawerRoute = selectedDrawerRoute,
        drawerItemFocusRequesters = drawerItemFocusRequesters,
        sidebarOwnsFocus = showSidebar && drawerState.currentValue == DrawerValue.Open,
        sidebarHasFocus = drawerHasFocus
    )

    // Applied per root destination (not on the NavHost container) so it only changes
    // with the collapse setting, never during a navigation transition.
    val rootContentInset by animateDpAsState(
        targetValue = if (sidebarCollapsed) {
            NuvioTheme.spacing.none
        } else {
            classicSidebarOffset()
        },
        animationSpec = tween(NuvioMotion.tokens.durations.medium),
        label = "rootContentInset"
    )
    // Live TV pages keep the old rule: room for the menu only while it's showing. It slides only when the
    // collapse setting changes. Coming back from full screen it is there at once: sliding in then made the guide
    // and the Sports video box grow and shrink to fit over a third of a second, the video lagging behind its box.
    val collapseChanged = remember { mutableStateOf(sidebarCollapsed) }.let { last ->
        (last.value != sidebarCollapsed).also { SideEffect { last.value = sidebarCollapsed } }
    }
    val forkPageInset by animateDpAsState(
        targetValue = if (showSidebar && !sidebarCollapsed) {
            classicSidebarOffset()
        } else {
            NuvioTheme.spacing.none
        },
        animationSpec = if (collapseChanged) tween(NuvioMotion.tokens.durations.medium) else androidx.compose.animation.core.snap(),
        label = "forkPageInset"
    )
    val contentModifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { keyEvent ->
                    // Long-press Back on a root route directly opens the sidebar,
                    // bypassing the "scroll row to start" BackHandler in home content.
                    if (keyEvent.key == Key.Back) {
                        if (
                            keyEvent.type == KeyEventType.KeyDown &&
                            showSidebar &&
                            drawerState.currentValue == DrawerValue.Closed &&
                            currentRoute in rootRoutes &&
                            // Live TV fork: in the guide and on Sports, holding Back returns to
                            // full screen (Sports opens the menu itself when nothing's playing).
                            currentRoute != Screen.LiveTv.route &&
                            currentRoute != Screen.Sports.route &&
                            keyEvent.nativeKeyEvent.isLongPress
                        ) {
                            if (!longPressBackHeld.value) {
                                longPressBackHeld.value = true
                                pendingSidebarFocusRequest = true
                                drawerState.setValue(DrawerValue.Open)
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (longPressBackHeld.value) {
                            if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    false
                }
                .onKeyEvent { keyEvent ->
                    val openKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
                    if (
                        showSidebar &&
                        drawerState.currentValue == DrawerValue.Closed &&
                        keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key == openKey
                    ) {
                        if (currentRoute == Screen.Music.route) {
                            false // Music uses Left for its own rail; Back opens the menu there
                        } else if (focusManager.moveFocus(if (isRtl) FocusDirection.Right else FocusDirection.Left)) {
                            // Move across the current content row first. With the rail hidden,
                            // Left opens the menu only after there is no in-content target.
                            true
                        } else {
                            pendingSidebarFocusRequest = true
                            drawerState.setValue(DrawerValue.Open)
                            true
                        }
                    } else {
                        false
                    }
                }
    return PresentationShell(
        contentModifier = contentModifier,
        sidebarExpanded = drawerState.currentValue == DrawerValue.Open,
        rootContentInset = rootContentInset,
        forkPageInset = forkPageInset,
        requestAppExit = onExitApp,
        openSidebar = {
            pendingSidebarFocusRequest = true
            drawerState.setValue(DrawerValue.Open)
        },
        chrome = {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = { drawerValue ->
                    if (showSidebar || legacySidebarPresence > 0.01f) {
                        val drawerWidth = if (drawerValue == DrawerValue.Open) openDrawerWidth else closedDrawerWidth
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(drawerWidth)
                                .graphicsLayer {
                                    alpha = legacySidebarPresence
                                    translationX = -(1f - legacySidebarPresence) * 80.dp.toPx()
                                }
                                .then(
                                    if (!pill) Modifier.background(NuvioTheme.colors.Background)
                                    // One long pill, frosted while it is open over the page.
                                    else Modifier
                                        .padding(vertical = SIDE_PILL_MARGIN)
                                        .padding(start = SIDE_PILL_MARGIN)
                                        .then(
                                            if (drawerWidth <= SIDE_PILL_MARGIN) Modifier
                                            else Modifier.skinPanel(
                                                androidx.compose.foundation.shape.RoundedCornerShape(sidebarTokens.panelRadius),
                                                kind = if (drawerValue == DrawerValue.Open) SkinPanelKind.FLOATING else SkinPanelKind.RESTING
                                            )
                                        )
                                )
                                .padding(vertical = if (pill) NuvioTheme.spacing.none else NuvioTheme.spacing.card.outer)
                                .selectableGroup()
                                .onFocusChanged { drawerHasFocus = it.hasFocus }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                        legacyDrawerInteractionVersion++
                                    }
                                    val closeKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                                    if (keyEvent.key == closeKey && keyEvent.type == KeyEventType.KeyDown) {
                                        drawerState.setValue(DrawerValue.Closed)
                                        pendingContentFocusTransfer = true // Launcher: as Back does
                                        true
                                    } else {
                                        false
                                    }
                                }
                        ) {
                            val isExpanded = drawerValue == DrawerValue.Open
                            val itemWidth by animateDpAsState(
                                targetValue = if (isExpanded) openDrawerItemWidth else NuvioTheme.sizes.avatars.md,
                                animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
                                label = "legacySidebarItemWidth"
                            )

                            // Every page in one menu. Slimmer items, a thin line between
                            // Nuvio's pages and the Live TV pages, Settings kept at the bottom, and the
                            // list in the middle of the menu (scrolling if it ever doesn't fit).
                            val renderItem: @Composable (DrawerItem) -> Unit = { item ->
                                key(item.route) {
                                    Column {
                                        if (item.sectionStart) {
                                            Box(
                                                Modifier
                                                    .offset(x = itemInset)
                                                    .width(itemWidth)
                                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                                                    .height(1.dp)
                                                    .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.14f))
                                            )
                                        }
                                        LegacySidebarButton(
                                            label = item.label,
                                            iconRes = item.iconRes,
                                            icon = item.icon,
                                            selected = selectedDrawerRoute == item.route,
                                            expanded = isExpanded,
                                            badge = item.badge,
                                            trailingIcon = null,
                                            launcherItem = item,
                                            onClick = {
                                                keyboardController?.hide()
                                                // An app shortcut opens the app; the menu closes behind it.
                                                item.appPackage?.let {
                                                    drawerState.setValue(DrawerValue.Closed)
                                                    com.nuvio.tv.launcher.LauncherMenuActions.open(it)
                                                    return@LegacySidebarButton
                                                }
                                                onNavigate(item.route)
                                                navigateToDrawerRoute(
                                                    navController = navController,
                                                    currentRoute = currentRoute,
                                                    targetRoute = item.route
                                                )
                                                drawerState.setValue(DrawerValue.Closed)
                                                pendingContentFocusTransfer = currentRoute == item.route
                                            },
                                            modifier = Modifier.focusRequester(
                                                drawerItemFocusRequesters.getValue(item.route)
                                            )
                                                // Up / Down go to the item above / below,
                                                // across the gap above Settings too (with fewer pages in
                                                // the menu, Down from the last one landed on the page).
                                                .focusProperties {
                                                    val i = drawerItems.indexOfFirst { it.route == item.route }
                                                    drawerItems.getOrNull(i + 1)?.let { n -> drawerItemFocusRequesters[n.route]?.let { down = it } }
                                                    if (i > 0) drawerItems.getOrNull(i - 1)?.let { p -> drawerItemFocusRequesters[p.route]?.let { up = it } }
                                                }
                                                .width(itemWidth)
                                                .offset(x = itemInset)
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .fillMaxSize()
                                    .padding(vertical = 8.dp)
                            ) {
                                // Its room is kept while the menu is closed, so the icons don't jump when it opens.
                                val menuLogoShown by com.nuvio.tv.launcher.rememberMenuLogoShown()
                                if (menuLogoShown) Box(
                                    Modifier.fillMaxWidth().padding(vertical = NuvioTheme.spacing.sm).height(com.nuvio.tv.launcher.MENU_LOGO_HEIGHT),
                                    contentAlignment = Alignment.Center
                                ) { if (isExpanded) com.nuvio.tv.launcher.MenuLogo() }
                                // Shrinks a little to fit when the pages don't (Settings → Sidebar).
                                val fitMenu = com.nuvio.tv.livetv.ui.LocalSideMenuFit.current
                                androidx.compose.foundation.layout.BoxWithConstraints(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                ) {
                                    val room = maxHeight - 8.dp
                                    // Shrinks towards the icons' middle, so they stay in the middle of the menu.
                                    val iconsAt = (itemInset + NuvioTheme.sizes.avatars.md / 2) / maxWidth.coerceAtLeast(1.dp)
                                    val pagesScroll = androidx.compose.foundation.rememberScrollState()
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .listEdgeFade(pagesScroll)
                                            .verticalScroll(pagesScroll)
                                            // Room for the highlighted item, which grows a little.
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .shrinkToFit(fitMenu, room, iconsAt)
                                                .heightIn(min = room),
                                            verticalArrangement = sideMenuArrangement(drawerItems.count { it.pinnedBottom }),
                                            horizontalAlignment = Alignment.Start
                                        ) {
                                            drawerItems.filter { !it.pinnedBottom }.forEach { renderItem(it) }
                                        }
                                    }
                                }
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                    horizontalAlignment = Alignment.Start
                                ) {
                                    drawerItems.filter { it.pinnedBottom }.forEach { renderItem(it) }
                                }
                            }
                    }
                }
                }
            ) { Box(Modifier.fillMaxSize()) }
            com.nuvio.tv.mobile.MobileMenuBackdrop(drawerState.currentValue == DrawerValue.Open) { drawerState.setValue(DrawerValue.Closed) }
        }
    )
}

/** The gap around the long pill, so it floats clear of the screen's edges. */
private val SIDE_PILL_MARGIN = 16.dp

/** The same for the menu standing against the edge. */
private val SIDE_BAR_INSET = 6.dp

/** How wide the closed menu is: the pill with its margin, or the entries with [SIDE_BAR_INSET] either side. */
@Composable
private fun classicSidebarWidth(): androidx.compose.ui.unit.Dp =
    if (NuvioTheme.skin.sideMenuPill) NuvioTheme.sizes.avatars.md + SIDE_PILL_MARGIN + SIDE_PILL_INSET * 2
    else NuvioTheme.sizes.avatars.md + SIDE_BAR_INSET * 2

/** Between the menu and what a page starts with, whatever the page: room for a highlighted card to grow in. */
private val SIDE_BAR_GAP = 10.dp

/** The same beside the floating pill, whose edge shows, so the page needs more room to not look crammed against it. */
private val SIDE_PILL_GAP = 24.dp

/** Where a page starts beside the menu when it keeps [PAGE_START_MARGIN] itself, so its content comes out that gap from it. */
@Composable
internal fun classicSidebarOffset(): androidx.compose.ui.unit.Dp =
    classicSidebarWidth() + (if (NuvioTheme.skin.sideMenuPill) SIDE_PILL_GAP else SIDE_BAR_GAP) - PAGE_START_MARGIN

/** From the pill's edge to its entries, the same on both sides whether it is open or not. */
private val SIDE_PILL_INSET = 4.dp

/**
 * The room the classic side menu takes at the screen's start: its own width while it shows, none otherwise. The
 * pages' shared inset ([LocalForkPageInset]) is narrower than the menu, which cuts off what starts right at it.
 */
@Composable
internal fun classicSidebarRoom(): androidx.compose.ui.unit.Dp =
    classicSidebarWidth() * (LocalForkPageInset.current / classicSidebarOffset())

@Composable
private fun LegacySidebarButton(
    label: String,
    iconRes: Int?,
    icon: ImageVector?,
    selected: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    badge: Boolean = false,
    trailingIcon: ImageVector? = null,
    /** Launcher: an app shortcut's logo and playing dot come from it. */
    launcherItem: DrawerItem? = null,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val itemShape = NuvioTheme.shapes.navItem
    // On the floating pill the page you are on stays marked while the menu is closed.
    val pill = NuvioTheme.skin.sideMenuPill
    val backgroundColor by animateColorAsState(
        targetValue = skinNavFill(isFocused, when {
            isFocused -> NuvioTheme.colors.FocusBackground
            expanded && selected -> NuvioTheme.colors.Secondary
            else -> Color.Transparent
        }, selected = selected && (expanded || pill)),
        label = "legacySidebarItemBackground"
    )
    val contentColor by animateColorAsState(
        targetValue = skinNavContent(isFocused, when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            else -> NuvioTheme.colors.TextSecondary
        }, selected = expanded && selected),
        label = "legacySidebarItemContent"
    )
    val iconTint by animateColorAsState(
        targetValue = skinNavContent(isFocused, when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            selected -> NuvioTheme.colors.Secondary
            NuvioTheme.skin.navIcon != null -> NuvioTheme.skin.navIcon ?: NuvioTheme.colors.TextSecondary
            !expanded -> NuvioTheme.colors.TextTertiary
            else -> NuvioTheme.colors.TextSecondary
        }, selected = selected && (expanded || pill)),
        label = "legacySidebarItemIconTint"
    )
    val selectedCollapsedIconBrush = if (selected && !expanded && !pill) {
        NuvioTheme.palette.accentBrush()
    } else {
        null
    }
    val itemScale by animateFloatAsState(
        // The highlighted entry nearly fills the menu: it has no room to grow much.
        targetValue = if (isFocused && expanded && !pill) 1.03f else 1f,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
        label = "legacySidebarItemScale"
    )

    Card(
        onClick = onClick,
        // Hold OK on an app in the side menu for its menu (unpin, rename, icon).
        onLongClick = com.nuvio.tv.launcher.SidebarPageMenuRequest.longClickFor(launcherItem), // apps and pages
        modifier = modifier
            .then(com.nuvio.tv.ui.components.sidebarAppFade(launcherItem?.appLeaving)) // Launcher: a playing app fades
            // Live TV fork: slimmer items, so every page fits in the one menu.
            .height(42.dp)
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
                transformOrigin = TransformOrigin.Center
            }
            .then(com.nuvio.tv.launcher.sidebarCarried(launcherItem)) // Move
            .focusProperties { canFocus = expanded }
            .onFocusChanged { isFocused = it.hasFocus },
        colors = CardDefaults.colors(
            containerColor = backgroundColor,
            focusedContainerColor = backgroundColor,
        ),
        border = CardDefaults.border(
            border = androidx.tv.material3.Border.None,
            focusedBorder = androidx.tv.material3.Border(
                border = androidx.compose.foundation.BorderStroke(NuvioStrokes.tokens.thin, Color.Transparent),
                shape = itemShape
            )
        ),
        shape = CardDefaults.shape(shape = itemShape),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = label
                    role = Role.Tab
                    this.selected = selected
                }
        ) {
        if (launcherItem?.appPackage != null) com.nuvio.tv.ui.components.SidebarAppIcon( // Launcher
            bitmap = launcherItem.appIcon,
            glyph = launcherItem.appIconGlyph,
            tint = iconTint,
            modifier = Modifier
                .size(NuvioComponents.tokens.sidebar.iconSize)
                .align(Alignment.CenterStart)
                .offset(x = 13.dp)
        ) else DrawerItemIcon(
            iconRes = iconRes,
            icon = icon,
            tint = iconTint,
            brush = selectedCollapsedIconBrush,
            modifier = Modifier
                .size(NuvioComponents.tokens.sidebar.iconSize)
                .align(Alignment.CenterStart)
                .offset(x = 13.dp)
        )
        // Live TV fork: something is recording: a small red dot on the icon, like a badge.
        if (badge) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 13.dp + NuvioComponents.tokens.sidebar.iconSize - 6.dp, y = (-9).dp)
                    .size(9.dp)
                    .background(NuvioTheme.colors.Error, CircleShape)
            )
        }
        // Launcher: playing in the background (the dot fades in and out).
        if (launcherItem != null) {
            com.nuvio.tv.ui.components.SidebarPlayingDot(
                visible = !badge && launcherItem.nowPlaying,
                color = NuvioTheme.colors.Secondary,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 13.dp + NuvioComponents.tokens.sidebar.iconSize - 6.dp, y = (-9).dp)
            )
        }
        if (expanded) {
            // Live TV fork: every label the same size, small enough for all of them to fit (see
            // SidebarLabel).
            SidebarLabel(
                text = label,
                color = contentColor,
                textAlign = TextAlign.Start,
                key = label + if (trailingIcon != null) "|arrow" else "",
                sharesSize = launcherItem?.appPackage == null, // Launcher: app names don't shrink the menu
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 54.dp, end = if (trailingIcon != null) 44.dp else 14.dp)
            )
            // Live TV fork: the arrow on an entry that opens its own list.
            if (trailingIcon != null) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 14.dp)
                        .size(22.dp)
                )
            }
        }
    }
}
}
