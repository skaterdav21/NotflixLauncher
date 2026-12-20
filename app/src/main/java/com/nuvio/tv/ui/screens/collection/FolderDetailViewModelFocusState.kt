package com.nuvio.tv.ui.screens.collection

import kotlinx.coroutines.flow.update

fun FolderDetailViewModel.selectTab(index: Int) {
    _uiState.update { it.copy(selectedTabIndex = index) }
}
/**
 * Reintento de una pestaña con error: repite la carga que ya existe para esa fuente, sin
 * cambiar qué se pide. La pantalla oficial no ofrecía botón; la rama Notflix de M49 lo usa.
 */
fun FolderDetailViewModel.retryTab(tabIndex: Int) {
    val tab = _uiState.value.tabs.getOrNull(tabIndex) ?: return
    val source = tab.source ?: return
    _uiState.update { state ->
        val tabs = state.tabs.toMutableList()
        if (tabIndex < tabs.size) {
            tabs[tabIndex] = tabs[tabIndex].copy(isLoading = true, error = null)
        }
        state.copy(tabs = tabs)
    }
    loadSourceForTab(tabIndex, source)
}

fun FolderDetailViewModel.saveTabFocusState(
    tabIndex: Int,
    verticalScrollIndex: Int,
    verticalScrollOffset: Int,
    focusedItemKey: String?
) {
    val nextState = FolderDetailGridFocusState(
        verticalScrollIndex = verticalScrollIndex,
        verticalScrollOffset = verticalScrollOffset,
        focusedItemKey = focusedItemKey,
        hasSavedFocus = true
    )
    _tabFocusStates.update { states ->
        if (states[tabIndex] == nextState) states else states + (tabIndex to nextState)
    }
}
fun FolderDetailViewModel.saveRowsFocusState(
    verticalScrollIndex: Int,
    verticalScrollOffset: Int,
    focusedRowKey: String?,
    focusedItemKeyByRow: Map<String, String>,
    catalogRowScrollStates: Map<String, Int>,
    catalogRowScrollAnchors: Map<String, String>,
    focusedRowIndex: Int = 0,
    focusedItemIndex: Int = 0
) {
    val nextState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState(
        verticalScrollIndex = verticalScrollIndex,
        verticalScrollOffset = verticalScrollOffset,
        focusedRowKey = focusedRowKey,
        focusedItemKeyByRow = focusedItemKeyByRow,
        catalogRowScrollStates = catalogRowScrollStates,
        catalogRowScrollAnchors = catalogRowScrollAnchors,
        focusedRowIndex = focusedRowIndex,
        focusedItemIndex = focusedItemIndex,
        hasSavedFocus = true
    )
    if (_rowsFocusState.value != nextState) {
        _rowsFocusState.value = nextState
    }
}
fun FolderDetailViewModel.saveFollowLayoutFocusState(
    verticalScrollIndex: Int,
    verticalScrollOffset: Int,
    focusedRowKey: String?,
    focusedItemKeyByRow: Map<String, String>,
    catalogRowScrollStates: Map<String, Int>,
    catalogRowScrollAnchors: Map<String, String>,
    focusedRowIndex: Int = 0,
    focusedItemIndex: Int = 0
) {
    val nextState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState(
        verticalScrollIndex = verticalScrollIndex,
        verticalScrollOffset = verticalScrollOffset,
        focusedRowKey = focusedRowKey,
        focusedItemKeyByRow = focusedItemKeyByRow,
        catalogRowScrollStates = catalogRowScrollStates,
        catalogRowScrollAnchors = catalogRowScrollAnchors,
        focusedRowIndex = focusedRowIndex,
        focusedItemIndex = focusedItemIndex,
        hasSavedFocus = true
    )
    if (_followLayoutFocusState.value != nextState) {
        _followLayoutFocusState.value = nextState
    }
}
fun FolderDetailViewModel.saveFollowLayoutGridFocusState(
    verticalScrollIndex: Int,
    verticalScrollOffset: Int,
    focusedItemKey: String?
) {
    val nextState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState(
        verticalScrollIndex = verticalScrollIndex,
        verticalScrollOffset = verticalScrollOffset,
        focusedItemKey = focusedItemKey,
        hasSavedFocus = true
    )
    if (_followLayoutFocusState.value != nextState) {
        _followLayoutFocusState.value = nextState
    }
}
