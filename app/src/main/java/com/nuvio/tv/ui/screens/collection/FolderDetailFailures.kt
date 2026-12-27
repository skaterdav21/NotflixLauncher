package com.nuvio.tv.ui.screens.collection

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.ErrorState
import kotlinx.coroutines.flow.update

/** The row a source keeps when a request fails: its titles, but never the loading placeholders (they'd shimmer forever). */
internal fun CatalogRow.afterFailure(): CatalogRow? =
    takeUnless { it.items.firstOrNull()?.id?.startsWith("__placeholder_") == true }?.copy(isLoading = false)

/** Every source has answered and none has a title to show. */
internal fun FolderDetailUiState.nothingLoaded(): Boolean {
    val sources = tabs.filterNot { it.isAllTab }
    return sources.isNotEmpty() && sources.none { it.isLoading || !it.catalogRow?.items.isNullOrEmpty() }
}

/** Every source failed: "All" says so too, instead of loading forever. */
internal fun FolderDetailViewModel.failAllTab() {
    _uiState.update { state ->
        val error = state.tabs.firstNotNullOfOrNull { tab -> tab.error.takeIf { !tab.isAllTab } } ?: return@update state
        state.copy(tabs = state.tabs.map { if (it.isAllTab) it.copy(isLoading = false, error = error) else it })
    }
}

/** Retry: the sources that failed are asked again; the others stay as they are. */
internal fun FolderDetailViewModel.retryFailedSources() {
    val failed = _uiState.value.tabs.withIndex().filter { (_, tab) -> !tab.isAllTab && tab.error != null && tab.source != null }
    if (failed.isEmpty()) return
    _uiState.update { state ->
        state.copy(tabs = state.tabs.map { if (it.error != null) it.copy(isLoading = true, error = null) else it })
    }
    rebuildFollowLayoutState()
    failed.forEach { (index, tab) -> tab.source?.let { loadSourceForTab(index, it) } }
}

/** A folder with nothing to show: what went wrong and Retry, or that there's nothing in it. */
@Composable
internal fun FolderNothingHere(tabs: List<FolderTab>, onRetry: () -> Unit, focusRetry: Boolean) {
    val error = tabs.firstNotNullOfOrNull { it.error }
    if (error != null) ErrorState(message = error, onRetry = onRetry, focusRetry = focusRetry)
    else EmptyScreenState(
        title = stringResource(R.string.catalog_see_all_empty_title),
        subtitle = stringResource(R.string.catalog_see_all_empty_subtitle),
        icon = Icons.Default.GridView
    )
}
