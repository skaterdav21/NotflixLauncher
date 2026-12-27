package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import android.widget.Toast
import androidx.compose.runtime.Composable
import com.nuvio.tv.ui.screens.home.reportAppsRowFocus
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledAppsViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/**
 * The Apps row on Home (Classic and Grid layouts; the Modern layout draws its own tiles): the installed apps,
 * like a TV launcher's app row. Where it sits, and whether it shows, is set in Reorder Home Catalogs.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun InstalledAppsHomeRow(
    startPadding: Dp,
    titleStyle: TextStyle? = null,
    /**
     * How much wider than the Apps Row Card Width number this layout draws a poster of the same-named poster Width
     * setting, so Large apps are as wide as Large posters (each layout scales its posters differently).
     */
    widthScale: Float = 1f,
    /** Width over height of this layout's posters (portrait mode), so banner tiles are as tall as the posters. Null: 16:9. */
    tileAspect: Float? = null,
    viewModel: InstalledAppsViewModel = hiltViewModel()
) {
    // Folder pages and other screens reuse the home rows' layout; the Apps row is only for Home itself.
    if (!com.nuvio.tv.livetv.home.LocalLiveTvHomeActions.current.onHome) return
    val apps by viewModel.homeApps.collectAsStateWithLifecycle()
    var actionsFor by remember { mutableStateOf<com.nuvio.tv.core.apps.InstalledApp?>(null) }
    val move = rememberAppMoveState()
    val context = LocalContext.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // After each step the carried app gets the focus back and is kept on screen: when it moved to a place that was not
    // composed (off the row's edge) the highlight was lost and the D-pad did nothing, so moving seemed to freeze.
    val requesters = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    val carriedIndex = apps.indexOfFirst { it.packageName == move.carrying }
    androidx.compose.runtime.LaunchedEffect(move.carrying, carriedIndex) {
        val pkg = move.carrying ?: return@LaunchedEffect
        if (carriedIndex < 0) return@LaunchedEffect
        val info = listState.layoutInfo
        val visible = info.visibleItemsInfo
        val shown = visible.firstOrNull { it.index == carriedIndex }
        val fullyVisible = shown != null && shown.offset >= info.viewportStartOffset &&
            shown.offset + shown.size <= info.viewportEndOffset - info.afterContentPadding
        if (!fullyVisible) {
            when {
                visible.isEmpty() || carriedIndex < visible.first().index -> listState.animateScrollToItem(carriedIndex)
                else -> listState.animateScrollToItem((carriedIndex - (visible.size - 1)).coerceAtLeast(0))
            }
        }
        repeat(6) {
            if ((requesters.getOrPut(pkg) { androidx.compose.ui.focus.FocusRequester() }).tryRequestFocus()) {
                return@LaunchedEffect
            }
            kotlinx.coroutines.delay(40)
        }
    }
    // "Go to Apps Row" button action: the first app takes the focus once the row is on screen.
    val jumpNonce by com.nuvio.tv.ui.screens.home.AppsRowJump.nonce.collectAsStateWithLifecycle()
    val firstPackage = apps.firstOrNull()?.packageName
    androidx.compose.runtime.LaunchedEffect(jumpNonce, firstPackage) {
        val pkg = firstPackage ?: return@LaunchedEffect
        if (!com.nuvio.tv.ui.screens.home.AppsRowJump.takeFocus()) return@LaunchedEffect
        listState.scrollToItem(0)
        repeat(30) {
            androidx.compose.runtime.withFrameNanos { }
            if ((requesters.getOrPut(pkg) { androidx.compose.ui.focus.FocusRequester() }).tryRequestFocus()) {
                return@LaunchedEffect
            }
        }
    }
    // An app hidden from the row: once it's gone, the app that slid into its place (or the new last one) takes the
    // focus. Left alone, the focus went to the app after that one.
    var hiddenFrom by remember { androidx.compose.runtime.mutableStateOf<Pair<String, Int>?>(null) }
    val shownPackages = apps.map { it.packageName }
    androidx.compose.runtime.LaunchedEffect(hiddenFrom, shownPackages) {
        val (gone, at) = hiddenFrom ?: return@LaunchedEffect
        if (gone in shownPackages) return@LaunchedEffect
        hiddenFrom = null
        val pkg = shownPackages.getOrNull(at.coerceAtMost(shownPackages.lastIndex)) ?: return@LaunchedEffect
        repeat(30) {
            androidx.compose.runtime.withFrameNanos { }
            if ((requesters.getOrPut(pkg) { androidx.compose.ui.focus.FocusRequester() }).tryRequestFocus()) {
                return@LaunchedEffect
            }
        }
    }
    if (apps.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp)) {
        Text(
            text = stringResource(R.string.apps_title),
            style = titleStyle ?: MaterialTheme.typography.headlineMedium,
            color = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.spokenHeading().padding(start = startPadding, bottom = 10.dp)
        )
        // The row eases into its end instead of stopping hard (rememberRowEndEase).
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides
                com.nuvio.tv.ui.screens.home.rememberRowEndEase(androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current, listState)
        ) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = startPadding, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.rowEdgeFade(listState, startPadding).appMoveKeys(move) { delta ->
                    val carried = apps.firstOrNull { it.packageName == move.carrying } ?: return@appMoveKeys
                    val step = clampedStep(apps.indexOf(carried), delta, apps.lastIndex)
                    if (step != 0) viewModel.move(carried, step)
                }
            ) {
                items(apps, key = { it.packageName }) { app ->
                    InstalledAppCard(
                        app = app,
                        loadImage = viewModel::image,
                        onClick = { if (!move.placeAt(app.packageName, apps.map { it.packageName })) viewModel.launch(app) },
                        onLongClick = { actionsFor = app },
                        modifier = Modifier.focusRequester(requesters.getOrPut(app.packageName) { androidx.compose.ui.focus.FocusRequester() })
                            .reportAppsRowFocus(app) { viewModel.image(it) },
                        width = com.nuvio.tv.core.apps.rememberAppsRowSize().widthDp.dp * widthScale,
                        showLabel = false,
                        bannerAspect = tileAspect,
                        moving = move.carrying == app.packageName
                    )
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
                Toast.makeText(context, com.nuvio.tv.mobile.touchHint(R.string.app_move_hint, R.string.mobile_move_hint_touch), Toast.LENGTH_SHORT).show()
            },
            onAppInfo = { viewModel.openAppInfo(app) },
            onRename = { viewModel.rename(app, it) },
            iconChooser = viewModel.iconChooser(app),
            onSetHidden = {
                if (it) hiddenFrom = app.packageName to index
                viewModel.setHidden(app, it)
            },
            onSetHiddenOnPage = null, // on Home, Hide means from Home
            onSetPinned = { viewModel.setPinned(app, it) },
            canChangeBackground = true,
            onDismiss = { actionsFor = null }
        )
    }
}
