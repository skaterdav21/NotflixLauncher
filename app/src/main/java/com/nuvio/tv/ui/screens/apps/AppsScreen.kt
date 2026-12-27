package com.nuvio.tv.ui.screens.apps

import com.nuvio.tv.ui.components.menuReturn
import androidx.compose.foundation.layout.Arrangement
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import android.widget.Toast
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.ui.components.appMoveKeys
import com.nuvio.tv.ui.components.clampedStep
import com.nuvio.tv.ui.components.rememberAppMoveState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.components.InstalledAppCard
import com.nuvio.tv.ui.components.fittedCardWidth
import com.nuvio.tv.mobile.besideMenuPill
import com.nuvio.tv.mobile.underMenuPill
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The Apps page: the apps on the device, in a grid, without the ones this profile hid from it (the gear
 * panel's Apps on Home still lists those). OK opens one; long-press opens its menu.
 */
@Composable
fun AppsScreen(viewModel: InstalledAppsViewModel = hiltViewModel()) {
    val apps by viewModel.pageApps.collectAsStateWithLifecycle()
    val allApps by viewModel.apps.collectAsStateWithLifecycle()
    val hiddenCount = allApps.count { it.hiddenOnPage }
    val first = remember { FocusRequester() }
    var actionsFor by remember { mutableStateOf<com.nuvio.tv.core.apps.InstalledApp?>(null) }
    val move = rememberAppMoveState()
    val gridState = rememberLazyGridState()
    // The Home Apps row's size and orientation (Settings → Launcher): as wide as a poster and, when portrait, as tall
    // as one, so the tiles here match Home's rather than being small banners. Home's Small stops at Compact here: every
    // tile on this page has its name under it.
    val landscape = com.nuvio.tv.core.apps.rememberAppsRowLandscape()
    val tileWidth = com.nuvio.tv.core.apps.rememberAppsRowSize().widthDp.coerceAtLeast(com.nuvio.tv.core.apps.AppsRowSize.COMPACT.widthDp).dp * (if (landscape) 1.5f else 1f)
    val tileAspect = if (landscape) null else 2f / 3f
    val menuShape = com.nuvio.tv.core.apps.rememberAppTileShape(menu = true)
    // Pills show every name in full: one height, and as wide as the longest name needs (fewer to a row).
    val pills = menuShape == com.nuvio.tv.core.apps.AppTileShape.PILL
    val nameStyle = MaterialTheme.typography.titleSmall
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val pillWidth = remember(apps, nameStyle, density) {
        val longest = apps.maxOfOrNull { measurer.measure(it.label, nameStyle, maxLines = 1).size.width } ?: 0
        // The pill's padding (6 each side), its logo (the pill's height less that padding), the gap and the name's end padding.
        val chrome = 6.dp + (PILL_HEIGHT - 12.dp) + 12.dp + 10.dp + 6.dp + 4.dp
        (with(density) { longest.toDp() } + chrome).coerceIn(180.dp, 440.dp)
    }
    val gridCellWidth = if (pills) pillWidth else com.nuvio.tv.core.apps.AppTileShapeStore.widthFor(tileWidth, menuShape)
    val context = LocalContext.current
    LaunchedEffect(apps.isNotEmpty()) {
        if (apps.isNotEmpty()) runCatching { first.requestFocus() }
    }
    // Hiding an app from this page takes away the card that had focus: put focus back on the first app.
    var refocus by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(refocus) {
        if (refocus == 0) return@LaunchedEffect
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        runCatching { first.requestFocus() }
    }
    // A focus handle per app, so the one being carried can be given the focus back (and kept on screen) after each step:
    // when it moves to a place that isn't composed yet (the top row, scrolled away) the highlight used to be lost and the
    // D-pad then did nothing.
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(pkg: String): FocusRequester =
        if (apps.firstOrNull()?.packageName == pkg) first else requesters.getOrPut(pkg) { FocusRequester() }
    val carriedIndex = apps.indexOfFirst { it.packageName == move.carrying }
    LaunchedEffect(move.carrying, carriedIndex) {
        val pkg = move.carrying ?: return@LaunchedEffect
        if (carriedIndex < 0) return@LaunchedEffect
        val info = gridState.layoutInfo
        val visible = info.visibleItemsInfo
        val shown = visible.firstOrNull { it.index == carriedIndex }
        val fullyVisible = shown != null && shown.offset.y >= info.viewportStartOffset &&
            shown.offset.y + shown.size.height <= info.viewportEndOffset
        if (!fullyVisible) {
            when {
                visible.isEmpty() || carriedIndex < visible.first().index -> gridState.animateScrollToItem(carriedIndex)
                else -> gridState.animateScrollToItem((carriedIndex - (visible.size - 1)).coerceAtLeast(0))
            }
        }
        repeat(6) {
            if (requesterFor(pkg).tryRequestFocus()) return@LaunchedEffect
            kotlinx.coroutines.delay(40)
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .menuReturn()
            .padding(top = 28.dp, start = 48.dp, end = 48.dp)
    ) {
        if (hiddenCount > 0) {
            Text(
                text = androidx.compose.ui.res.pluralStringResource(R.plurals.apps_hidden_note, hiddenCount, hiddenCount),
                style = MaterialTheme.typography.bodyMedium,
                color = NuvioTheme.colors.TextSecondary,
                modifier = Modifier.besideMenuPill(28.dp).padding(top = 4.dp)
            )
        }
        if (apps.isEmpty()) {
            // Every app hidden: the note above says where they are.
            if (hiddenCount == 0) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.apps_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextSecondary
                )
            }
        } else {
            BoxWithConstraints {
            // A pill stays as wide as the longest name needs.
            val cellWidth = if (pills) pillWidth else fittedCardWidth(maxWidth, gridCellWidth, TILE_GAP)
            LazyVerticalGrid(
                // Fixed-size cells: Adaptive stretches its columns to fill the row, so the tiles never came out the Home size.
                columns = GridCells.FixedSize(cellWidth),
                contentPadding = PaddingValues(top = if (hiddenCount > 0) 18.dp else underMenuPill(46.dp) - 28.dp, bottom = 40.dp),
                horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .appMoveKeys(
                        state = move,
                        // Apps per row on screen right now, for the up/down steps.
                        rowSize = {
                            val visible = gridState.layoutInfo.visibleItemsInfo
                            visible.count { it.offset.y == visible.firstOrNull()?.offset?.y }.coerceAtLeast(1)
                        }
                    ) { delta ->
                        val carried = apps.firstOrNull { it.packageName == move.carrying } ?: return@appMoveKeys
                        val step = clampedStep(apps.indexOf(carried), delta, apps.lastIndex)
                        if (step != 0) viewModel.moveOnPage(carried, step)
                    }
            ) {
                items(apps, key = { it.packageName }) { app ->
                    InstalledAppCard(
                        app = app,
                        loadImage = viewModel::image,
                        onClick = { if (!move.placeAt(app.packageName, apps.map { it.packageName })) viewModel.launch(app) },
                        onLongClick = { actionsFor = app },
                        moving = move.carrying == app.packageName,
                        modifier = Modifier.focusRequester(requesterFor(app.packageName)),
                        // Hidden from the Home row: still here so it can be shown again.
                        dimmed = app.hidden,
                        width = if (pills) pillWidth else tileWidth * (cellWidth / gridCellWidth),
                        menu = true,
                        bannerAspect = tileAspect,
                        pillHeight = if (pills) PILL_HEIGHT else null
                    )
                }
            }
            }
        }
    }
    actionsFor?.let { app ->
        val index = apps.indexOfFirst { it.packageName == app.packageName }
        if (index < 0) actionsFor = null else com.nuvio.tv.ui.components.InstalledAppActionsDialog(
            app = app,
            canMove = apps.size > 1,
            onMove = {
                move.pickUp(app.packageName)
                Toast.makeText(context, com.nuvio.tv.mobile.touchHint(R.string.app_move_hint, R.string.mobile_move_hint_touch), Toast.LENGTH_SHORT).show()
            },
            onAppInfo = { viewModel.openAppInfo(app) },
            onRename = { viewModel.rename(app, it) },
            iconChooser = viewModel.iconChooser(app),
            // On the Apps page, Hide means from this page; Show on Home only for an app hidden from Home.
            onSetHidden = if (app.hidden) { { viewModel.setHidden(app, it) } } else null,
            onSetHiddenOnPage = { viewModel.setHiddenOnPage(app, it); if (it) refocus++ },
            onSetPinned = { viewModel.setPinned(app, it) },
            onDismiss = { actionsFor = null }
        )
    }
}

/** The Apps page's pills: one height, with a small logo, whatever their width. */
private val PILL_HEIGHT = 52.dp

/** Between two tiles in a line. */
private val TILE_GAP = 16.dp
