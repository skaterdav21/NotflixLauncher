@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.BoxScope
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.mobile.MobileTouchDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.ui.screens.party.PartyDrawerContent
import com.nuvio.tv.ui.screens.party.PartyViewModel
import com.nuvio.tv.cameras.CamerasPanel
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.components.InstalledAppActionsDialog
import com.nuvio.tv.ui.components.InstalledAppCard
import com.nuvio.tv.ui.components.appMoveKeys
import com.nuvio.tv.ui.components.clampedStep
import com.nuvio.tv.ui.components.rememberAppMoveState
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.quietTap
import com.nuvio.tv.ui.util.spokenHeading

private enum class DrawerMode { MENU, APPS, CAMERAS, PARTY }

/**
 * The gear at the top right of Home: a side panel with Apps (the installed apps, opened right in the
 * panel), Watch Party, the launcher's settings and Android's own settings. Home closes it. Holding the Home button opens
 * it over any other page or app (LauncherGearPanel, GearPanelActivity).
 */
@Composable
fun HomeSettingsDrawer(
    onDismiss: () -> Unit,
    onOpenNuvioSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenLibrary: () -> Unit = {},
    /** Open straight on the apps list (a remote button mapped to "Open Apps"). */
    startInApps: Boolean = false,
    /** Watch with the party, from Watch Party in the panel. */
    onOpenWatchParty: (ActiveParty) -> Unit = {},
    /** Opened on Home, whose top bar already has the Now Playing card. */
    onHome: Boolean = false,
    appsViewModel: InstalledAppsViewModel = hiltViewModel(),
    partyViewModel: PartyViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val partyAvailable by partyViewModel.party.available.collectAsStateWithLifecycle()
    val allApps by appsViewModel.apps.collectAsStateWithLifecycle()
    // Apps hidden from this panel are listed in Settings > Hidden apps, where they're brought back.
    val apps = remember(allApps) { allApps.filterNot { it.hiddenInGear } }
    var mode by remember(startInApps) { mutableStateOf(if (startInApps) DrawerMode.APPS else DrawerMode.MENU) }
    var actionsFor by remember { mutableStateOf<InstalledApp?>(null) }
    var cameFrom by remember { mutableStateOf<HomeQuickTile?>(null) }
    val move = rememberAppMoveState()
    val first = remember { FocusRequester() }

    val handleBack = { if (mode != DrawerMode.MENU) mode = DrawerMode.MENU else onDismiss() }

    Dialog(
        onDismissRequest = handleBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true, dismissOnClickOutside = true)
    ) {
        LaunchedEffect(mode) {
            repeat(2) { withFrameNanos { } }
            runCatching { first.requestFocus() }
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = NuvioTheme.skin.drawerScrim))
                // Home always means "go to the launcher's home page": close the panel, let the press through.
                .onPreviewKeyEvent { event ->
                    // An app or a tile is being carried: its list takes the keys (Back and OK drop it).
                    if (move.carrying != null) return@onPreviewKeyEvent false
                    val native = event.nativeKeyEvent
                    // Back steps back one level (the app list goes back to the menu, the menu closes).
                    // Handled here, on release, rather than leaving it to the dialog.
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE) {
                        if (native.action == AndroidKeyEvent.ACTION_UP && !native.isCanceled) handleBack()
                        return@onPreviewKeyEvent true
                    }
                    if (native.keyCode == AndroidKeyEvent.KEYCODE_HOME && native.action == AndroidKeyEvent.ACTION_UP) onDismiss()
                    false
                }
                .quietTap(onDismiss)
        ) {
            HomeSidePanel {
                when (mode) {
                    // Laid out like Google TV's quick settings (see HomeQuickSettings.kt).
                    DrawerMode.MENU -> HomeQuickSettingsPanel(
                        firstFocus = first,
                        move = move,
                        onOpenApps = { cameFrom = HomeQuickTile.APPS; mode = DrawerMode.APPS },
                        onOpenCameras = { cameFrom = HomeQuickTile.CAMERAS; mode = DrawerMode.CAMERAS },
                        onOpenNuvioSettings = onOpenNuvioSettings,
                        onOpenLibrary = onOpenLibrary,
                        onOpenWatchParty = { cameFrom = HomeQuickTile.WATCH_PARTY; mode = DrawerMode.PARTY },
                        showNowPlaying = !onHome,
                        partyAvailable = partyAvailable,
                        onDismiss = onDismiss,
                        cameFrom = cameFrom
                    )
                    DrawerMode.CAMERAS -> CamerasPanel(firstFocus = first, onDismiss = onDismiss)
                    DrawerMode.PARTY -> PartyDrawerContent(onWatch = { onDismiss(); onOpenWatchParty(it) })
                    DrawerMode.APPS -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            stringResource(R.string.apps_title),
                            style = MaterialTheme.typography.headlineSmall,
                            color = NuvioTheme.colors.TextPrimary,
                            modifier = Modifier.spokenHeading()
                        )
                        if (apps.isEmpty()) {
                            Text(stringResource(R.string.apps_empty), color = NuvioTheme.colors.TextSecondary)
                        } else {
                            val recent = rememberRecentApps()
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .appMoveKeys(move, rowSize = { 2 }) { delta ->
                                        val carried = apps.firstOrNull { it.packageName == move.carrying } ?: return@appMoveKeys
                                        val step = clampedStep(apps.indexOf(carried), delta, apps.lastIndex)
                                        if (step != 0) appsViewModel.moveAmongAll(carried, step)
                                    }
                            ) {
                                if (recent.isNotEmpty()) item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        DrawerAppsHeading(R.string.gear_panel_recent_apps)
                                        RecentAppsLine(
                                            recent,
                                            firstModifier = Modifier.focusRequester(first),
                                            onOpen = { pkg -> apps.firstOrNull { it.packageName == pkg }?.let { if (appsViewModel.launch(it)) onDismiss() } },
                                            onLongClick = { pkg -> actionsFor = apps.firstOrNull { it.packageName == pkg } }
                                        )
                                        DrawerAppsHeading(R.string.gear_panel_all_apps, Modifier.padding(top = 8.dp))
                                    }
                                }
                                items(apps, key = { it.packageName }) { app ->
                                    InstalledAppCard(
                                        app = app,
                                        loadImage = appsViewModel::image,
                                        onClick = { if (!move.placeAt(app.packageName, apps.map { it.packageName }) && appsViewModel.launch(app)) onDismiss() },
                                        onLongClick = { actionsFor = app },
                                        modifier = if (recent.isEmpty() && app == apps.first()) Modifier.focusRequester(first) else Modifier,
                                        moving = move.carrying == app.packageName,
                                        width = 158.dp,
                                        menu = true
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        actionsFor?.let { app ->
            val index = apps.indexOfFirst { it.packageName == app.packageName }
            if (index < 0) actionsFor = null else InstalledAppActionsDialog(
                app = app,
                canMove = apps.size > 1,
                onMove = {
                    move.pickUp(app.packageName)
                    android.widget.Toast.makeText(context, com.nuvio.tv.mobile.touchHint(R.string.app_move_hint, R.string.mobile_move_hint_touch), android.widget.Toast.LENGTH_SHORT).show()
                },
                onAppInfo = { appsViewModel.openAppInfo(app) },
            onRename = { appsViewModel.rename(app, it) },
                iconChooser = appsViewModel.iconChooser(app),
                // Here Hide means from this list; an app hidden elsewhere can be shown there again.
                onSetHidden = if (app.hidden) { { appsViewModel.setHidden(app, it) } } else null,
                onSetHiddenOnPage = if (app.hiddenOnPage) { { appsViewModel.setHiddenOnPage(app, it) } } else null,
                onSetHiddenInGear = { appsViewModel.setHiddenInGear(app, it) },
                onSetPinned = { appsViewModel.setPinned(app, it) },
                canPinToGear = true,
                onDismiss = { actionsFor = null },
                onHome = onDismiss
            )
        }
    }
}

/** The panel at Home's right side: quick settings, and the bell's notifications. */
@Composable
internal fun BoxScope.HomeSidePanel(content: @Composable BoxScope.() -> Unit) = Surface(
    modifier = Modifier
        .align(Alignment.CenterEnd)
        .fillMaxHeight()
        // Narrow enough that the tiles hug their labels ("Launcher settings" on one line or two).
        .width(440.dp)
        .padding(24.dp)
        .skinPanel(RoundedCornerShape(NuvioTheme.skin.drawerCorner), fill = NuvioTheme.colors.BackgroundElevated)
        .quietTap(),
    // Drawn by skinPanel: Nuvio's dialog surface (docs/THEME.md), or the theme's glass.
    shape = androidx.compose.ui.graphics.RectangleShape,
    colors = SurfaceDefaults.colors(containerColor = Color.Transparent),
    content = content
)

@Composable
private fun DrawerAppsHeading(textRes: Int, modifier: Modifier = Modifier) = Text(
    stringResource(textRes),
    style = MaterialTheme.typography.titleSmall,
    color = NuvioTheme.colors.TextSecondary,
    modifier = modifier.spokenHeading()
)
