package com.nuvio.tv

import com.nuvio.tv.livetv.home.LiveTvHomeDrawer
import com.nuvio.tv.ui.appearance.PresentationShell
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.tv.material3.Text
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioRadii
import com.nuvio.tv.ui.components.SkinPanelKind
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberDrawerItemFocusRequesters
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import android.view.ViewTreeObserver
import com.nuvio.tv.livetv.record.LiveTvRecordingService
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Movie
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.rememberMediaAccess
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.colorResource
import com.nuvio.tv.ui.components.StartupSplashScreen
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import kotlin.math.roundToInt

@Composable
internal fun rememberModernSidebarShell(
    contentFocusRequester: FocusRequester,
    longPressBackHeld: MutableState<Boolean>,
    navController: NavHostController,
    currentRoute: String?,
    rootRoutes: Set<String>,
    drawerItems: List<DrawerItem>,
    selectedDrawerRoute: String?,
    selectedDrawerItem: DrawerItem,
    sidebarCollapsed: Boolean,
    modernSidebarBlurEnabled: Boolean,
    activeProfileName: String,
    activeProfileColorHex: String,
    activeProfileAvatarImageUrl: String?,
    showProfileSelector: Boolean,
    onNavigate: (String) -> Unit,
    onExitApp: () -> Unit,
    launcherMode: () -> Boolean = { false },
    onToggleLiveTvGroup: () -> Unit = {},
    onSidebarExpandedChange: (Boolean) -> Unit = {},
    // Unused since the profile left the menu and the pill (1.3.0); kept so callers still compile.
    onSwitchProfile: () -> Unit = {},
    floatingPillShowsProfile: Boolean = false
): PresentationShell {
    // Live TV fork: full screen now happens inside the Live TV screen (one video view that just
    // grows), which is one of the menu's pages, so the menu has to step aside for it.
    val liveTvFullscreen by com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.collectAsState()
    val showSidebar = currentRoute in rootRoutes && !liveTvFullscreen &&
        !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending
    // Music is full-bleed: no permanent collapsed strip or pill until the menu is opened.
    // Live TV fork: the whole app now behaves that way; Left/Menu/Back opens the menu.
    val hideSidebarRail = currentRoute == Screen.Music.route // Only Music is full-bleed; the pill follows "Hide floating pill" elsewhere
    val sidebarTokens = NuvioComponents.tokens.sidebar
    val collapsedSidebarWidth = if (sidebarCollapsed) NuvioTheme.spacing.none else sidebarTokens.collapsedWidth
    val openSidebarWidth = sidebarTokens.expandedWidth

    val focusManager = LocalFocusManager.current
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val drawerItemFocusRequesters = rememberDrawerItemFocusRequesters(drawerItems)
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    var isSidebarExpanded by remember { mutableStateOf(false) }
    // Side-menu Move (hold OK on a page): what's shown, and the carried page keeps the focus.
    androidx.compose.runtime.SideEffect { com.nuvio.tv.launcher.SidebarPageMenuRequest.publish(drawerItems, isSidebarExpanded) }
    com.nuvio.tv.launcher.SidebarCarriedFocus(drawerItems, drawerItemFocusRequesters)
    var sidebarCollapsePending by remember { mutableStateOf(false) }
    // The menu stays open while a page is carried (the dialog that chose Move can fold it away).
    val sidebarCarrying = com.nuvio.tv.launcher.SidebarPageMenuRequest.move.carrying
    LaunchedEffect(sidebarCarrying) {
        if (sidebarCarrying != null && showSidebar) { isSidebarExpanded = true; sidebarCollapsePending = false }
    }
    var pendingContentFocusTransfer by remember { mutableStateOf(false) }
    var pendingSidebarFocusRequest by remember { mutableStateOf(false) }
    var sidebarHasFocus by remember { mutableStateOf(false) }
    val focusedDrawerIndexState = remember { mutableIntStateOf(-1) }
    var isFloatingPillIconOnly by remember { mutableStateOf(false) }
    val pillExpandRequestCountState = remember { mutableIntStateOf(0) }
    val keepFloatingPillExpanded = false
    val keepSidebarFocusDuringCollapse =
        isSidebarExpanded || sidebarCollapsePending || pendingContentFocusTransfer

    LaunchedEffect(showSidebar) {
        if (!showSidebar) {
            isSidebarExpanded = false
            sidebarCollapsePending = false
            pendingContentFocusTransfer = false
            pendingSidebarFocusRequest = false
            isFloatingPillIconOnly = false
        }
    }

    // Collapse sidebar when navigating between root routes (e.g. Settings -> Home via Back)
    LaunchedEffect(currentRoute) {
        if (isSidebarExpanded && showSidebar) {
            sidebarCollapsePending = true
        }
    }

    LaunchedEffect(keepFloatingPillExpanded, showSidebar) {
        if (!showSidebar || keepFloatingPillExpanded) {
            isFloatingPillIconOnly = false
        }
    }

    // Expand pill label briefly after navigating to a different root route
    LaunchedEffect(selectedDrawerRoute) {
        if (showSidebar && !isSidebarExpanded) {
            isFloatingPillIconOnly = false
            pillExpandRequestCountState.intValue += 1
        }
    }

    BackHandler(
        enabled = currentRoute in rootRoutes &&
            currentRoute != Screen.Music.route && // Music handles its own Back
            !isSidebarExpanded && !sidebarCollapsePending
    ) {
        isSidebarExpanded = true
        sidebarCollapsePending = false
    }

    BackHandler(enabled = currentRoute in rootRoutes && isSidebarExpanded && !sidebarCollapsePending) {
        if (longPressBackHeld.value) return@BackHandler
        if (launcherMode()) {
            // As the Home app, Back must never leave: the sidebar collapses back onto the page it opened from.
            pendingContentFocusTransfer = true // Launcher: to the card you were on, not the top bar's score
            sidebarCollapsePending = true
        } else {
            onExitApp()
        }
    }

    LaunchedEffect(sidebarCollapsePending, isSidebarExpanded, showSidebar) {
        if (!showSidebar || !sidebarCollapsePending) {
            return@LaunchedEffect
        }
        if (!isSidebarExpanded) {
            sidebarCollapsePending = false
            return@LaunchedEffect
        }
        delay(95L)
        isSidebarExpanded = false
        sidebarCollapsePending = false
    }

    FloatingPillAutoCollapseEffect(
        showSidebar = showSidebar,
        isFloatingPillIconOnly = isFloatingPillIconOnly,
        keepFloatingPillExpanded = keepFloatingPillExpanded,
        isSidebarExpanded = isSidebarExpanded,
        pillExpandRequestCount = pillExpandRequestCountState,
        onCollapse = { isFloatingPillIconOnly = true }
    )

    val sidebarVisible = showSidebar && (isSidebarExpanded || !sidebarCollapsed)
    val sidebarHazeState = remember { HazeState() }
    // Panel is always laid out at full expanded width; open/close is
    // purely a graphicsLayer transform (scale + alpha) so Compose never
    // re-layouts and haze doesn't re-render blur every frame.
    val sidebarWidth = if (sidebarVisible) openSidebarWidth else collapsedSidebarWidth
    val animationDuration = if (sidebarVisible) 400 else 300
    val animationEasing = if (sidebarVisible) FastOutSlowInEasing else FastOutLinearInEasing

    // Slides the sidebar/pill in and out when moving between root and non-root routes.
    val sidebarPresenceState = animateFloatAsState(
        targetValue = if (showSidebar) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (showSidebar) NuvioMotion.tokens.durations.medium else 520,
            easing = FastOutSlowInEasing
        ),
        label = "sidebarPresence" // theme-check: ok: animation debug label
    )
    val sidebarHasPresence by remember { derivedStateOf { sidebarPresenceState.value > 0.01f } }
    val sidebarSurfaceAlphaState = animateFloatAsState(
        targetValue = if (isSidebarExpanded) 1f else 0f,
        animationSpec = tween(durationMillis = if (isSidebarExpanded) 280 else 200, easing = animationEasing),
        label = "sidebarSurfaceAlpha"
    )
    val shouldApplySidebarHaze = showSidebar && modernSidebarBlurEnabled
    val sidebarTransition = updateTransition(
        targetState = isSidebarExpanded,
        label = "sidebarTransition"
    )
    // Labels and icons are always at full size — the panel is rendered
    // complete and the open/close animation is purely graphicsLayer.
    val sidebarLabelAlpha = 1f
    val sidebarExpandProgressState = sidebarTransition.animateFloat(
        transitionSpec = {
            if (targetState) {
                tween(durationMillis = NuvioMotion.tokens.durations.sidebarPanelIn, easing = FastOutSlowInEasing)
            } else {
                tween(durationMillis = NuvioMotion.tokens.durations.sidebarPanelOut, easing = LinearOutSlowInEasing)
            }
        },
        label = "sidebarExpandProgress"
    ) { expanded ->
        if (expanded) 1f else 0f
    }

    // derivedStateOf prevents per-frame recomposition — only triggers when the boolean crosses the threshold
    val sidebarBlocksContentKeys by remember { derivedStateOf { sidebarExpandProgressState.value > 0.2f } }
    val sidebarShowExpandedPanel by remember { derivedStateOf { sidebarExpandProgressState.value > 0.01f } }
    val sidebarShowCollapsedPill by remember { derivedStateOf { sidebarExpandProgressState.value < 0.98f } }

    val sidebarIconScale = 1f
    val sidebarDeflateOffsetY = NuvioTheme.spacing.none

    LaunchedEffect(isSidebarExpanded) {
        onSidebarExpandedChange(isSidebarExpanded)
    }

    // Back with the sidebar open closes it onto the page underneath. Composed only while it is open, so its
    // callback is the newest and runs before the pages' own (Library, Search, Calendar, the guide, nuTube...
    // open the sidebar with a handler of their own and turn it off while it is open) and the back stack's,
    // which went Home.
    if (launcherMode() && isSidebarExpanded && !sidebarCollapsePending && currentRoute in rootRoutes) {
        BackHandler {
            if (longPressBackHeld.value) return@BackHandler
            // In the Live TV list, Back returns to the main menu first.
            if (drawerItems.any { it.isGroup && it.groupOpen }) { onToggleLiveTvGroup(); return@BackHandler }
            pendingContentFocusTransfer = true
            sidebarCollapsePending = true
        }
    }

    // Live TV fork: Back in the Live TV list returns to the main menu.
    val liveTvListShowing = drawerItems.any { it.isGroup && it.groupOpen }
    BackHandler(enabled = currentRoute in rootRoutes && isSidebarExpanded && !sidebarCollapsePending && liveTvListShowing) {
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

    LaunchedEffect(isSidebarExpanded, sidebarCollapsePending, pendingContentFocusTransfer, showSidebar) {
        if (!showSidebar || !pendingContentFocusTransfer || isSidebarExpanded || sidebarCollapsePending) {
            return@LaunchedEffect
        }
        repeat(2) { withFrameNanos { } }
        // Opened from Home's Live TV row: back to it, else to the row the page was on.
        if (!LiveTvHomeDrawer.focusIfOpen()) runCatching { contentFocusRequester.requestFocus() }
        pendingContentFocusTransfer = false
    }

    LaunchedEffect(isSidebarExpanded, pendingSidebarFocusRequest, showSidebar, selectedDrawerRoute) {
        if (!showSidebar || !pendingSidebarFocusRequest || !isSidebarExpanded) {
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
        sidebarOwnsFocus = showSidebar && isSidebarExpanded && !sidebarCollapsePending,
        sidebarHasFocus = sidebarHasFocus
    )

    val rootModifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                // Consume all Back key events after long-press until released,
                // preventing the exit-app BackHandler from firing during the hold.
                if (longPressBackHeld.value && keyEvent.key == Key.Back) {
                    if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                    return@onPreviewKeyEvent true
                }
                false
            }
    val contentModifier = Modifier
                .fillMaxSize()
                .then(
                    if (shouldApplySidebarHaze) Modifier.hazeSource(state = sidebarHazeState)
                    else Modifier
                )
                .onPreviewKeyEvent { keyEvent ->
                    // Long-press Back on a root route directly opens the sidebar,
                    // bypassing the "scroll row to start" BackHandler in home content.
                    if (keyEvent.key == Key.Back) {
                        if (
                            keyEvent.type == KeyEventType.KeyDown &&
                            showSidebar &&
                            !isSidebarExpanded &&
                            !sidebarCollapsePending &&
                            currentRoute in rootRoutes &&
                            // Live TV fork: in the guide and on Sports, holding Back returns to
                            // full screen (Sports opens the menu itself when nothing's playing).
                            currentRoute != Screen.LiveTv.route &&
                            currentRoute != Screen.Sports.route &&
                            keyEvent.nativeKeyEvent.isLongPress
                        ) {
                            if (!longPressBackHeld.value) {
                                longPressBackHeld.value = true
                                isSidebarExpanded = true
                                sidebarCollapsePending = false
                                pendingSidebarFocusRequest = true
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (longPressBackHeld.value) {
                            if (keyEvent.type == KeyEventType.KeyUp) longPressBackHeld.value = false
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (
                        isSidebarExpanded &&
                        !sidebarCollapsePending &&
                        sidebarBlocksContentKeys &&
                        keyEvent.type == KeyEventType.KeyDown &&
                        isBlockedContentKey(keyEvent.key)
                    ) {
                        true
                    } else {
                        false
                    }
                }
                .onKeyEvent { keyEvent ->
                    if (showSidebar && !isSidebarExpanded && keyEvent.type == KeyEventType.KeyDown) {
                        if (!keepFloatingPillExpanded) {
                            when (keyEvent.key) {
                                Key.DirectionDown -> isFloatingPillIconOnly = true
                                Key.DirectionUp -> {
                                    isFloatingPillIconOnly = false
                                    pillExpandRequestCountState.intValue += 1
                                }
                                else -> Unit
                            }
                        }
                        val openKey = if (isRtl) Key.DirectionRight else Key.DirectionLeft
                        if (keyEvent.key == openKey) {
                            // Live TV and Music use Left for their own navigation/focus. Back opens
                            // the Nuvio menu from those sections instead.
                            if (currentRoute == Screen.Music.route) {
                                false // Music uses Left for its own rail; Back opens the menu there
                            } else if (focusManager.moveFocus(if (isRtl) FocusDirection.Right else FocusDirection.Left)) {
                                // Preserve leftward row navigation even though the sidebar rail
                                // is hidden; open the menu only when content has no left target.
                                true
                            } else {
                                isSidebarExpanded = true
                                sidebarCollapsePending = false
                                pendingSidebarFocusRequest = true
                                true
                            }
                        } else {
                            false
                        }
                    } else {
                        false
                    }
                }
    return PresentationShell(
        rootModifier = rootModifier,
        contentModifier = contentModifier,
        sidebarExpanded = isSidebarExpanded,
        requestAppExit = onExitApp,
        openSidebar = {
            isSidebarExpanded = true
            sidebarCollapsePending = false
            pendingSidebarFocusRequest = true
        },
        chrome = {

        com.nuvio.tv.mobile.MobileMenuBackdrop(isSidebarExpanded) { isSidebarExpanded = false; sidebarCollapsePending = false }
        if ((showSidebar && (sidebarVisible || sidebarShowExpandedPanel)) || sidebarHasPresence) {
                val panelShape = remember(sidebarTokens.panelRadius) {
                    RoundedCornerShape(sidebarTokens.panelRadius)
                }
                val showExpandedPanel = isSidebarExpanded || sidebarShowExpandedPanel

            if (showSidebar && (sidebarVisible || sidebarShowExpandedPanel)) Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .width(openSidebarWidth)
                        .padding(start = NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs, top = NuvioTheme.spacing.lg, bottom = NuvioTheme.spacing.md, end = NuvioTheme.spacing.sm)
                        .graphicsLayer {
                        val progress = sidebarExpandProgressState.value
                        alpha = sidebarSurfaceAlphaState.value
                            val s = 0.92f + 0.08f * progress
                            scaleX = s
                            scaleY = s
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        .selectableGroup()
                        .onFocusChanged { sidebarHasFocus = it.hasFocus }
                        .onPreviewKeyEvent { keyEvent ->
                            if (!isSidebarExpanded || keyEvent.type != KeyEventType.KeyDown) {
                                return@onPreviewKeyEvent false
                            }
                        // A page being moved (hold OK → Move) takes Up and Down itself.
                        if (com.nuvio.tv.launcher.SidebarPageMenuRequest.move.carrying != null) return@onPreviewKeyEvent false
                        val focusedDrawerIndex = focusedDrawerIndexState.intValue
                            when (keyEvent.key) {
                                Key.DirectionUp -> {
                                if (focusedDrawerIndex == 0) {
                                        true
                                    } else if (focusedDrawerIndex in 1..drawerItems.lastIndex) {
                                        // Live TV fork: straight to the item above (across the gap
                                        // above Settings, too).
                                        val prev = drawerItems[focusedDrawerIndex - 1].route
                                        val requester = drawerItemFocusRequesters[prev]
                                        if (requester == null || runCatching { requester.requestFocus() }.isFailure) {
                                            focusManager.moveFocus(FocusDirection.Up)
                                        }
                                        true
                                    } else {
                                        // Move focus within the sidebar; consume unconditionally
                                        // so focus never escapes into the content behind.
                                        focusManager.moveFocus(FocusDirection.Up)
                                        true
                                    }
                                }

                                Key.DirectionDown -> {
                                    if (focusedDrawerIndex == drawerItems.lastIndex) {
                                        // Already at the bottom drawer item — stay put.
                                        true
                                    } else if (focusedDrawerIndex in 0 until drawerItems.lastIndex) {
                                        // Live TV fork: straight to the next item. Settings sits at
                                        // the bottom after a gap; with fewer pages in the menu (no On
                                        // Demand or Recordings) the gap is big enough that moving
                                        // focus "down" landed on the page behind instead.
                                        val next = drawerItems[focusedDrawerIndex + 1].route
                                        val requester = drawerItemFocusRequesters[next]
                                        if (requester == null || runCatching { requester.requestFocus() }.isFailure) {
                                            focusManager.moveFocus(FocusDirection.Down)
                                        }
                                        true
                                    } else {
                                        focusManager.moveFocus(FocusDirection.Down)
                                        true
                                    }
                                }

                                Key.DirectionRight, Key.DirectionLeft -> {
                                    val collapseKey = if (isRtl) Key.DirectionLeft else Key.DirectionRight
                                    if (keyEvent.key == collapseKey) {
                                    pendingContentFocusTransfer = true // Launcher: as Back does
                                        sidebarCollapsePending = true
                                        true
                                    } else {
                                        false
                                    }
                                }

                                else -> false
                            }
                        }
                ) {
                    if (showExpandedPanel) {
                        ModernSidebarBlurPanel(
                            drawerItems = drawerItems,
                            selectedDrawerRoute = selectedDrawerRoute,
                            keepSidebarFocusDuringCollapse = keepSidebarFocusDuringCollapse,
                            sidebarLabelAlpha = sidebarLabelAlpha,
                            sidebarIconScale = sidebarIconScale,
                        sidebarExpandProgressState = sidebarExpandProgressState,
                            blurEnabled = modernSidebarBlurEnabled,
                            sidebarHazeState = sidebarHazeState,
                            panelShape = panelShape,
                            drawerItemFocusRequesters = drawerItemFocusRequesters,
                        onDrawerItemFocused = { focusedDrawerIndexState.intValue = it },
                            onDrawerItemClick = click@{ targetRoute ->
                                // Launcher: an app shortcut opens the app; the menu closes behind it.
                                drawerItems.firstOrNull { it.route == targetRoute }?.appPackage?.let {
                                    pendingSidebarFocusRequest = false
                                    isSidebarExpanded = false
                                    sidebarCollapsePending = false
                                    com.nuvio.tv.launcher.LauncherMenuActions.open(it)
                                    return@click
                                }
                                // Live TV fork: Live TV opens its list; its "‹ Live TV" row goes back.
                                if (targetRoute == LIVE_TV_GROUP_ROUTE) {
                                    if (drawerItems.none { it.isGroup && it.groupOpen }) pendingLiveTvListFocus = true
                                    onToggleLiveTvGroup()
                                    return@click
                                }
                                keyboardController?.hide()
                                onNavigate(targetRoute)
                                navigateToDrawerRoute(
                                    navController = navController,
                                    currentRoute = currentRoute,
                                    targetRoute = targetRoute
                                )
                                pendingSidebarFocusRequest = false
                                isSidebarExpanded = false
                                sidebarCollapsePending = false
                                pendingContentFocusTransfer = currentRoute == targetRoute
                            }
                        )
                    }
                }

                if (
                    !sidebarCollapsed &&
                    sidebarShowCollapsedPill &&
                    (selectedDrawerRoute != Screen.Search.route || com.nuvio.tv.mobile.rememberMenuPillAlways())
                ) {
                    // On a sideways phone the picture touched the title: closer to the edge there
                    val pillStart = if (com.nuvio.tv.mobile.rememberIsCompact()) NuvioTheme.spacing.xs else NuvioTheme.spacing.lg - NuvioTheme.spacing.xxs
                    CollapsedSidebarPill(
                        label = selectedDrawerItem.pillLabel ?: selectedDrawerItem.label,
                        iconRes = selectedDrawerItem.iconRes,
                        // Live TV fork: the Guide page shows as "Live TV" in the pill.
                        icon = if (selectedDrawerItem.route == Screen.LiveTv.route) Icons.Default.LiveTv else selectedDrawerItem.icon,
                        iconOnly = (isFloatingPillIconOnly && !keepFloatingPillExpanded) ||
                            selectedDrawerRoute == Screen.Search.route, // Its name would lie over the search box
                        blurEnabled = modernSidebarBlurEnabled,
                        hazeState = if (modernSidebarBlurEnabled) sidebarHazeState else null,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset {
                                IntOffset(
                                    pillStart.roundToPx(),
                                    (NuvioTheme.spacing.lg + sidebarDeflateOffsetY).roundToPx()
                                )
                            }
                            .graphicsLayer {
                                val progress = sidebarExpandProgressState.value
                                val presence = sidebarPresenceState.value
                                alpha = (1f - progress) * presence
                                translationX = -(1f - presence) * 80.dp.toPx()
                                val s = 0.9f + (0.1f * (1f - progress))
                                scaleX = s
                                scaleY = s
                                transformOrigin = TransformOrigin(0f, 0f)
                            },
                        onExpand = {
                            isSidebarExpanded = true
                            sidebarCollapsePending = false
                            pendingSidebarFocusRequest = true
                        }
                    )
                }
            }
        }
    )
}

@Composable
private fun CollapsedSidebarPill(
    label: String,
    iconRes: Int?,
    icon: ImageVector?,
    iconOnly: Boolean,
    blurEnabled: Boolean,
    hazeState: HazeState? = null,
    modifier: Modifier = Modifier,
    onExpand: () -> Unit
) {
    val pillShape = RoundedCornerShape(NuvioRadii.tokens.full)
    val colors = NuvioTheme.colors
    val bgElevated = colors.BackgroundElevated
    val bgCard = colors.BackgroundCard
    val borderBase = colors.Border
    val mediaColors = colors.media
    val pillBackgroundBrush = remember(blurEnabled) {
        val alpha = if (blurEnabled) 0.65f else 0.96f
        Brush.verticalGradient(listOf(
            Color(0xFF1C1C1E).copy(alpha = alpha),
            Color(0xFF1C1C1E).copy(alpha = alpha)
        ))
    }

    // Live TV fork: the redesigned Live TV / Sports top bars start after the pill, so they need its real edge.
    val pillRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            // Hidden for full screen: keep the measurements, so the screen under it doesn't shift when it returns.
            if (!com.nuvio.tv.livetv.ui.LiveTvFullscreen.active.value && !com.nuvio.tv.livetv.ui.LiveTvFullscreen.pending) {
                com.nuvio.tv.livetv.mui.NavChrome.pillEndPx.intValue = 0
                com.nuvio.tv.livetv.mui.NavChrome.pillBottomPx.intValue = 0
                com.nuvio.tv.livetv.mui.NavChrome.pillCenterYPx.intValue = 0
            }
        }
    }

    Row(
        modifier = modifier
            .focusProperties { canFocus = false }
            .onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                val rootW = c.findRootCoordinates().size.width
                // Measured from the start edge (the left in LTR, the right in RTL).
                com.nuvio.tv.livetv.mui.NavChrome.pillEndPx.intValue =
                    (if (pillRtl) rootW - b.left else b.right).roundToInt()
                com.nuvio.tv.livetv.mui.NavChrome.pillBottomPx.intValue = b.bottom.roundToInt()
                com.nuvio.tv.livetv.mui.NavChrome.pillCenterYPx.intValue = ((b.top + b.bottom) / 2f).roundToInt()
            }
            .clickable(onClick = onExpand)
            .semantics {
                role = Role.Button
                contentDescription = label
            }
            .padding(horizontal = NuvioTheme.spacing.hairline, vertical = NuvioTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .height(NuvioTheme.sizes.player.control)
                .then(
                    if (NuvioTheme.skin.panel != null) Modifier.skinPanel(pillShape, kind = SkinPanelKind.RESTING)
                    else Modifier
                        .clip(pillShape)
                        .then(
                            if (blurEnabled && hazeState != null) {
                                Modifier.hazeEffect(state = hazeState) {
                                    blurRadius = 24.dp
                                    inputScale = HazeInputScale.Fixed(0.66f)
                                }
                            } else {
                                Modifier
                            }
                        )
                        .background(brush = pillBackgroundBrush, shape = pillShape)
                )
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .padding(start = 5.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(NuvioTheme.sizes.sidebar.leadingVisual),
                    contentAlignment = Alignment.Center
                ) {
                    DrawerItemIcon(
                        iconRes = iconRes,
                        icon = icon,
                        tint = NuvioTheme.colors.text.onOverlay,
                        modifier = Modifier
                            .size(NuvioTheme.sizes.sidebar.leadingVisual - NuvioTheme.spacing.md)
                            .offset(y = (-0.5).dp)
                    )
                }

                AnimatedVisibility(
                    visible = !iconOnly,
                    enter = expandHorizontally(
                            animationSpec = tween(NuvioMotion.tokens.durations.fast, easing = FastOutSlowInEasing),
                            expandFrom = Alignment.Start,
                            clip = true
                        ),
                    exit = shrinkHorizontally(
                            animationSpec = tween(NuvioMotion.tokens.durations.fast, easing = FastOutSlowInEasing),
                            shrinkTowards = Alignment.Start,
                            clip = true
                        )
                ) {
                    Text(
                        text = sidebarLabelText(label),
                        inlineContent = sidebarLabelInline(NuvioTheme.colors.text.onOverlay),
                        color = NuvioTheme.colors.text.onOverlay,
                        style = androidx.tv.material3.MaterialTheme.typography.titleLarge.copy(
                            lineHeight = 30.sp
                        ),
                        modifier = Modifier
                            .padding(start = 9.dp, end = NuvioTheme.spacing.md - 5.dp)
                            .offset(y = (-0.5).dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// Auto-collapse the floating pill back to icon-only when the user reveals
// its label (DPAD UP from content) and then leaves it idle. The DPAD DOWN
// path already collapses it instantly, this just covers the case where the
// user releases UP and walks away.
@Composable
private fun FloatingPillAutoCollapseEffect(
    showSidebar: Boolean,
    isFloatingPillIconOnly: Boolean,
    keepFloatingPillExpanded: Boolean,
    isSidebarExpanded: Boolean,
    pillExpandRequestCount: androidx.compose.runtime.IntState,
    onCollapse: () -> Unit
) {
    val requestCount = pillExpandRequestCount.intValue
    LaunchedEffect(isFloatingPillIconOnly, keepFloatingPillExpanded, showSidebar, isSidebarExpanded, requestCount) {
        if (!showSidebar || isFloatingPillIconOnly || keepFloatingPillExpanded || isSidebarExpanded) {
            return@LaunchedEffect
        }
        delay(SIDEBAR_AUTO_COLLAPSE_DELAY_MS)
        onCollapse()
    }
}
