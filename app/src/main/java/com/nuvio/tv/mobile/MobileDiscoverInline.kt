package com.nuvio.tv.mobile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.ui.components.PosterCardDefaults
import com.nuvio.tv.ui.components.PosterCardStyle
import com.nuvio.tv.ui.screens.home.HeroBackdropState
import com.nuvio.tv.ui.screens.search.DiscoverSection
import com.nuvio.tv.ui.screens.search.SearchEvent
import com.nuvio.tv.ui.screens.search.SearchViewModel
import kotlin.math.roundToInt

/**
 * The phone's Search tab shows Discover under the search field (like the official mobile app) instead of
 * on a page of its own. It is the same section the Discover page draws, with touch in place of focus.
 */
@Composable
fun MobileDiscoverInline(
    viewModel: SearchViewModel,
    onNavigateToDetail: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()
    val watchedMovieIds by viewModel.watchedMovieIds.collectAsState()
    val watchedSeriesIds by viewModel.watchedSeriesIds.collectAsState()
    val posterCardStyle = remember(uiState.posterCardWidthDp, uiState.posterCardCornerRadiusDp) {
        PosterCardStyle(
            width = uiState.posterCardWidthDp.dp,
            height = (uiState.posterCardWidthDp * 1.5f).roundToInt().dp,
            cornerRadius = uiState.posterCardCornerRadiusDp.dp,
            focusedBorderWidth = PosterCardDefaults.Style.focusedBorderWidth,
            focusedScale = PosterCardDefaults.Style.focusedScale,
        )
    }
    LaunchedEffect(uiState.discoverLocation) {
        if (uiState.discoverLocation != DiscoverLocation.OFF) viewModel.ensureDiscoverLoaded()
    }
    if (uiState.discoverLocation == DiscoverLocation.OFF) return
    DiscoverSection(
        uiState = uiState,
        posterCardStyle = posterCardStyle,
        watchedMovieIds = watchedMovieIds,
        watchedSeriesIds = watchedSeriesIds,
        focusResults = false,
        firstItemFocusRequester = remember { FocusRequester() },
        focusedItemIndex = 0,
        shouldRestoreFocusedItem = false,
        onRestoreFocusedItemHandled = {},
        onNavigateToDetail = onNavigateToDetail,
        onDiscoverItemFocused = {},
        onSelectType = { viewModel.onEvent(SearchEvent.SelectDiscoverType(it)) },
        onSelectCatalog = { viewModel.onEvent(SearchEvent.SelectDiscoverCatalog(it)) },
        onSelectGenre = { viewModel.onEvent(SearchEvent.SelectDiscoverGenre(it)) },
        onLoadMore = { viewModel.onEvent(SearchEvent.LoadNextDiscoverResults) },
        onItemLongPress = { item, addonBaseUrl -> viewModel.posterOptions.show(item, addonBaseUrl) },
        modifier = modifier,
    )
}
