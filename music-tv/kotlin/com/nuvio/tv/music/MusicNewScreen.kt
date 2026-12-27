package com.nuvio.tv.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.HomeShelf
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.youtube.focusSoon

/** New, opened from its card on Discover: new albums and singles, then the charts. */
@Composable
internal fun MusicNewScreen(
    state: MusicExploreState,
    onBack: () -> Unit,
    onShelfItemClick: (HomeShelf, Int) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shelves = (state.releases + state.charts).filter { it.items.isNotEmpty() }
    val listState = rememberLazyListState()
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusSoon(backFocus) }
    Column(modifier.fillMaxSize()) {
        MusicPageHeader(
            stringResource(R.string.music_tab_new), stringResource(R.string.music_new_subtitle), onBack,
            Modifier.padding(horizontal = 26.dp, vertical = 8.dp), backFocus
        )
        val page = Modifier.weight(1f).fillMaxWidth()
        when {
            shelves.isEmpty() && (state.loading || state.extrasLoading) -> MusicLoading(page)
            shelves.isEmpty() && state.error != null -> MusicErrorState(state.error, onRetry, page)
            shelves.isEmpty() -> MusicEmptyState(
                title = stringResource(R.string.music_p2_no_music_yet),
                message = stringResource(R.string.music_p2_the_music_service_didn_t),
                modifier = page,
                onRetry = onRetry
            )
            else -> LazyColumn(
                state = listState,
                modifier = page.listTopFade(listState),
                contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)
            ) {
                itemsIndexed(shelves, key = { index, shelf -> "${shelf.title}#$index" }) { _, shelf ->
                    MusicLayoutShelf(shelf) { index -> onShelfItemClick(shelf, index) }
                }
            }
        }
    }
}
