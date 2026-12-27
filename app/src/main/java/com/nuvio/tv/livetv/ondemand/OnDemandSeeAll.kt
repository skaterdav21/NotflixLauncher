@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.ui.components.MenuButton
import com.nuvio.tv.ui.components.NuvioPageTop
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.livetv.ui.LiveType
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.ui.components.GridContentCard
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.components.fittedTo
import com.nuvio.tv.mobile.besideMenuPill
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * "See all" for an On Demand row, in Nuvio's own See all style (the same grid of poster cards
 * Nuvio shows for an addon catalog). More titles load as you scroll down; Back returns to the row.
 */
@Composable
internal fun OnDemandSeeAll(
    row: CatalogRow?,
    posterCardStyle: PosterCardStyle,
    showLabels: Boolean,
    onOpen: (metaId: String) -> Unit,
    onFocus: (MetaPreview) -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
    /** What the group is sorted by ("A–Z"), shown on the Sort button; null hides the button. */
    sortLabel: String? = null,
    onSort: () -> Unit = {},
    /** The watched mark on a card, like Home's. */
    isWatched: (MetaPreview) -> Boolean = { false },
    /** Holding OK on a card: Home's options (details, library, watched). */
    onLongPress: (MetaPreview) -> Unit = {},
    /** The name shown while the titles are still being read (a Tidy View folder). */
    title: String? = null,
    /** Read, and nothing in it: says so instead of loading. */
    empty: Boolean = false,
    /** More buttons after the name (a genre's Movies / Series). */
    headerExtra: (@Composable () -> Unit)? = null
) {
    BackHandler { onBack() }
    com.nuvio.tv.mobile.MobileInnerPage()

    val gridState = rememberLazyGridState()
    val firstFocus = remember { FocusRequester() }
    var focusedOnce by remember { mutableStateOf(false) }
    val items = row?.items.orEmpty()

    // More titles when you get near the end.
    LaunchedEffect(gridState, items.size, row?.hasMore) {
        snapshotFlow {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible to gridState.layoutInfo.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisible, total) ->
                if (total > 0 && lastVisible >= total - 10 && row?.hasMore == true) onLoadMore()
            }
    }

    // A new sort: back to the top, on the first poster.
    var lastSort by remember { mutableStateOf(sortLabel) }
    var resortPending by remember { mutableStateOf(false) }
    LaunchedEffect(sortLabel) {
        if (sortLabel == lastSort) return@LaunchedEffect
        lastSort = sortLabel
        resortPending = true
    }
    LaunchedEffect(resortPending, items.firstOrNull()?.id) {
        if (!resortPending || items.isEmpty()) return@LaunchedEffect
        runCatching { gridState.scrollToItem(0) }
        repeat(2) { withFrameNanos { } }
        runCatching { firstFocus.requestFocus() }
        resortPending = false
    }

    // Start on the first poster.
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isEmpty() || focusedOnce) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { firstFocus.requestFocus(); focusedOnce = true }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .pageBackground()
            .padding(vertical = NuvioTheme.spacing.xl)
    ) {
        NuvioPageTop(
            row?.catalogName ?: title ?: stringResource(R.string.home_rows_type_vod),
            Modifier.padding(horizontal = NuvioTheme.spacing.xxxl).besideMenuPill(NuvioTheme.spacing.xl),
            // Sort: Up from the first row of posters reaches it.
            beside = if (headerExtra == null && sortLabel == null) null else ({
                headerExtra?.invoke()
                if (sortLabel != null) SortButton(sortLabel, onSort)
            })
        )
        Spacer(Modifier.height(NuvioTheme.spacing.xl))

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (empty) com.nuvio.tv.livetv.ui.LiveText(
                    stringResource(R.string.iptv_od_folder_empty), size = LiveType.Title, color = NuvioTheme.colors.TextSecondary
                ) else LoadingIndicator()
            }
            return@Column
        }

        BoxWithConstraints {
        val fitted = posterCardStyle.fittedTo(maxWidth - NuvioTheme.spacing.xxxl - NuvioTheme.spacing.xl, NuvioTheme.spacing.md, landscape = false)
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = fitted.width),
            contentPadding = PaddingValues(
                start = NuvioTheme.spacing.xxxl,
                end = NuvioTheme.spacing.xl,
                top = NuvioTheme.spacing.md,
                bottom = NuvioTheme.spacing.xxl
            ),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
        ) {
            itemsIndexed(items, key = { index, item -> "$index:${item.id}" }) { index, item ->
                GridContentCard(
                    item = item,
                    posterCardStyle = fitted,
                    showLabel = showLabels,
                    focusRequester = if (index == 0) firstFocus else null,
                    isWatched = isWatched(item),
                    onLongPress = { onLongPress(item) },
                    onFocused = { onFocus(item) },
                    onClick = { onOpen(item.id) }
                )
            }
            if (row?.hasMore == true) {
                item(key = "loading_more") {
                    Box(
                        modifier = Modifier.padding(top = NuvioTheme.spacing.lg),
                        contentAlignment = Alignment.Center
                    ) { LoadingIndicator() }
                }
            }
        }
        }
    }
}

/** "Sort: A–Z" next to the group's name in See all. */
@Composable
private fun SortButton(label: String, onClick: () -> Unit) = MenuButton(onClick) { place, open ->
    NuvioActionButton(stringResource(R.string.iptv_od_sort_button, label), open, place, icon = Icons.AutoMirrored.Filled.Sort)
}
