package com.nuvio.tv

import com.nuvio.tv.ui.appearance.PresentationShell
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.verticalScroll
import com.nuvio.tv.livetv.ui.shrinkToFit
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.nuvio.tv.ui.components.BrandWordmark
import com.nuvio.tv.ui.components.ProfileAvatarCircle
import com.nuvio.tv.ui.navigation.NuvioNavHost
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.components.LauncherRailProfileAvatar
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioLayout
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioStrokes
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
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    onSwitchProfile: () -> Unit,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit,
    launcherMode: () -> Boolean = { false },
    onToggleLiveTvGroup: () -> Unit = {},
    onSidebarExpandedChange: (Boolean) -> Unit = {}
): PresentationShell {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerItemFocusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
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
    val closedDrawerWidth = if (sidebarCollapsed) NuvioTheme.spacing.none else sidebarTokens.legacyCollapsedWidth
    val openDrawerWidth = sidebarTokens.legacyExpandedWidth
    val openDrawerItemWidth = sidebarTokens.itemWidth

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

    // Live TV fork: back from the menu to Home, the Live TV row gets the highlight back only if
    // it had it when the menu opened (otherwise Nuvio returns to the row you were on).
    LaunchedEffect(drawerState.currentValue) {
        if (drawerState.currentValue == DrawerValue.Open) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuOpened()
        else if (currentRoute == Screen.Home.route) com.nuvio.tv.livetv.home.LiveTvHomeFocus.menuClosed()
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
        runCatching { contentFocusRequester.requestFocus() }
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
            NuvioLayout.tokens.sidebarContentOffset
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
            NuvioLayout.tokens.sidebarContentOffset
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
                                .background(NuvioTheme.colors.Background)
                                .padding(NuvioTheme.spacing.card.outer)
                                .selectableGroup()
                                .onFocusChanged { drawerHasFocus = it.hasFocus }
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type == KeyEventType.KeyDown) {
                                        legacyDrawerInteractionVersion++
                                    }
                                    val closeKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                                    if (keyEvent.key == closeKey && keyEvent.type == KeyEventType.KeyDown) {
                                        drawerState.setValue(DrawerValue.Closed)
                                        pendingContentFocusTransfer = false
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

                            if (isExpanded) {
                                Column(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .fillMaxWidth()
                                ) {
                                    Spacer(modifier = Modifier.height(30.dp))
                                    if (showProfileSelector && activeProfileName.isNotEmpty()) {
                                        var isProfileFocused by remember { mutableStateOf(false) }
                                        val profileItemShape = NuvioTheme.shapes.navItem
                                        val profileLeadingInset = NuvioTheme.spacing.lg + NuvioTheme.spacing.xxs
                                        val profileAvatarSize = NuvioTheme.sizes.sidebar.leadingVisual
                                        val profileLabelStart = 60.dp
                                        val profileGapAfterAvatar =
                                            (profileLabelStart - profileLeadingInset - profileAvatarSize).coerceAtLeast(NuvioTheme.spacing.none)
                                        val profileBgColor = if (isProfileFocused) NuvioTheme.colors.FocusBackground else Color.Transparent
                                        Box(
                                            modifier = Modifier.fillMaxWidth(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .width(itemWidth)
                                                    .height(sidebarTokens.itemHeight)
                                                    .background(color = profileBgColor, shape = profileItemShape)
                                                    .onFocusChanged { isProfileFocused = it.isFocused }
                                                    .clickable {
                                                        onSwitchProfile()
                                                        drawerState.setValue(DrawerValue.Closed)
                                                    }
                                                    .semantics { role = Role.Button },
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Spacer(modifier = Modifier.width(profileLeadingInset))
                                                ProfileAvatarCircle(
                                                    name = activeProfileName,
                                                    colorHex = activeProfileColorHex,
                                                    size = profileAvatarSize,
                                                    avatarImageUrl = activeProfileAvatarImageUrl,
                                                    imageCrossfade = false
                                                )
                                                Spacer(modifier = Modifier.width(profileGapAfterAvatar))
                                                Text(
                                                    text = activeProfileName,
                                                    color = if (isProfileFocused) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    textAlign = TextAlign.Start,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    } else {
                                        BrandWordmark(
                                            contentDescription = stringResource(R.string.app_name),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(42.dp)
                                        )
                                    }
                                }
                            } else if (showProfileSelector && activeProfileName.isNotEmpty()) {
                                LauncherRailProfileAvatar(
                                    name = activeProfileName,
                                    colorHex = activeProfileColorHex,
                                    avatarImageUrl = activeProfileAvatarImageUrl,
                                    itemWidth = itemWidth,
                                    itemHeight = sidebarTokens.itemHeight
                                )
                            }

                            // Live TV fork: every page in one menu. Slimmer items, a thin line between
                            // Nuvio's pages and the Live TV pages, Settings kept at the bottom, and the
                            // list starts below the logo (scrolling if it ever doesn't fit) instead of
                            // being centred, which grew up into the logo as pages were added.
                            val renderItem: @Composable (DrawerItem) -> Unit = { item ->
                                key(item.route) {
                                    Column {
                                        if (item.sectionStart) {
                                            Box(
                                                Modifier
                                                    .offset(x = NuvioTheme.spacing.md)
                                                    .width(itemWidth)
                                                    .padding(horizontal = 12.dp, vertical = 5.dp)
                                                    .height(1.dp)
                                                    .background(Color.White.copy(alpha = 0.14f))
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
                                                // Launcher: an app shortcut opens the app; the menu closes behind it.
                                                item.appPackage?.let {
                                                    drawerState.setValue(DrawerValue.Closed)
                                                    com.nuvio.tv.launcher.LauncherMenuActions.open(it)
                                                    return@LegacySidebarButton
                                                }
                                                keyboardController?.hide()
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
                                                // Live TV fork: Up / Down go to the item above / below,
                                                // across the gap above Settings too (with fewer pages in
                                                // the menu, Down from the last one landed on the page).
                                                .focusProperties {
                                                    val i = drawerItems.indexOfFirst { it.route == item.route }
                                                    drawerItems.getOrNull(i + 1)?.let { n -> drawerItemFocusRequesters[n.route]?.let { down = it } }
                                                    if (i > 0) drawerItems.getOrNull(i - 1)?.let { p -> drawerItemFocusRequesters[p.route]?.let { up = it } }
                                                }
                                                .width(itemWidth)
                                                .offset(x = NuvioTheme.spacing.md)
                                        )
                                    }
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .fillMaxSize()
                                    .padding(top = 92.dp, bottom = 8.dp)
                            ) {
                                // Shrinks a little to fit when the pages don't (Settings → Menu & Features).
                                val fitMenu = com.nuvio.tv.livetv.ui.LocalSideMenuFit.current
                                androidx.compose.foundation.layout.BoxWithConstraints(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                ) {
                                    val room = maxHeight - 8.dp
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                                            // Room for the highlighted item, which grows a little.
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .shrinkToFit(fitMenu, room, 0f),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
        }
    )
}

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
    val backgroundColor by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.FocusBackground
            expanded && selected -> NuvioTheme.colors.Secondary
            else -> Color.Transparent
        },
        label = "legacySidebarItemBackground"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            else -> NuvioTheme.colors.TextSecondary
        },
        label = "legacySidebarItemContent"
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            isFocused -> NuvioTheme.colors.TextPrimary
            expanded && selected -> NuvioTheme.colors.OnSecondary
            selected -> NuvioTheme.colors.Secondary
            !expanded -> NuvioTheme.colors.TextTertiary
            else -> NuvioTheme.colors.TextSecondary
        },
        label = "legacySidebarItemIconTint"
    )
    val selectedCollapsedIconBrush = if (selected && !expanded) {
        NuvioTheme.palette.accentBrush()
    } else {
        null
    }
    val itemScale by animateFloatAsState(
        targetValue = if (isFocused && expanded) 1.1f else 1f,
        animationSpec = tween(durationMillis = NuvioMotion.tokens.durations.fast, easing = NuvioMotion.tokens.easings.standard),
        label = "legacySidebarItemScale"
    )

    Card(
        onClick = onClick,
        // Launcher: hold OK on an app in the side menu for its menu (unpin, rename, icon).
        onLongClick = launcherItem?.appPackage?.let { pkg -> { com.nuvio.tv.launcher.LauncherSidebarAppMenuRequest.show(pkg) } },
        modifier = modifier
            .then(com.nuvio.tv.ui.components.sidebarAppFade(launcherItem?.appLeaving)) // Launcher: a playing app fades
            // Live TV fork: slimmer items, so every page fits in the one menu.
            .height(42.dp)
            .graphicsLayer {
                scaleX = itemScale
                scaleY = itemScale
                transformOrigin = TransformOrigin.Center
            }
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
                    .background(Color(0xFFE53935), CircleShape)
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
