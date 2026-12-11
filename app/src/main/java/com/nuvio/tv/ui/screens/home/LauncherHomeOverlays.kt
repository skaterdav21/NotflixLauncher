package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester

/**
 * Launcher: settings, notifications and TV inputs at the top right of Home, and the two panels they open.
 * `HomeScreen` makes one call to this from inside its content `Box`; the state lives here, not in `HomeScreen`.
 * Downloads is no longer here: Nuvio One moved it into Library. Home (the Home key, [scrollToTopTrigger]) closes the panels.
 */
@Composable
fun BoxScope.LauncherHomeOverlays(
    scrollToTopTrigger: Int,
    showHomeLoader: Boolean,
    onNavigateToSettings: () -> Unit,
    onOpenMusic: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    /** Notflix Launcher: lets the Notflix billboard hand focus Up to the bar, and the bar hand it back Down. */
    headerFocusRequester: FocusRequester? = null,
    onHeaderDown: (() -> Unit)? = null,
) {
    var showSettingsDrawer by rememberSaveable { mutableStateOf(false) }
    var showNotificationsDrawer by rememberSaveable { mutableStateOf(false) }
    var settingsDrawerInApps by remember { mutableStateOf(false) }
    // A remote button mapped to "Open Apps": the panel opens on its apps list.
    val gearAppsRequested by com.nuvio.tv.core.launcher.GearPanelRequest.pending.collectAsState()
    LaunchedEffect(gearAppsRequested) {
        if (!gearAppsRequested) return@LaunchedEffect
        com.nuvio.tv.core.launcher.GearPanelRequest.consume()
        showNotificationsDrawer = false
        settingsDrawerInApps = true
        showSettingsDrawer = true
    }

    var handledPanelCloseTrigger by rememberSaveable { mutableStateOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger != handledPanelCloseTrigger) {
            handledPanelCloseTrigger = scrollToTopTrigger
            showSettingsDrawer = false
            showNotificationsDrawer = false
        }
    }

    if (!showHomeLoader && !com.nuvio.tv.mobile.rememberIsMobileView()) { // Fork: no top bar in the mobile view
        HomeTopBarHeader(
            onNotificationsClick = { showNotificationsDrawer = true },
            onSettingsClick = { settingsDrawerInApps = false; showSettingsDrawer = true },
            modifier = Modifier.align(Alignment.TopEnd).then(
                if (onHeaderDown == null) Modifier else Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) { onHeaderDown(); true } else false
                }),
            entryFocusRequester = headerFocusRequester
        )
    }
    if (!showHomeLoader) HomeMusicPill(onOpenMusic)
    if (showSettingsDrawer) {
        HomeSettingsDrawer(
            onDismiss = { showSettingsDrawer = false; settingsDrawerInApps = false },
            startInApps = settingsDrawerInApps,
            onOpenNuvioSettings = onNavigateToSettings,
            onOpenLibrary = onOpenLibrary
        )
    }
    if (showNotificationsDrawer) {
        NotificationsDrawer(onDismiss = { showNotificationsDrawer = false })
    }
}
