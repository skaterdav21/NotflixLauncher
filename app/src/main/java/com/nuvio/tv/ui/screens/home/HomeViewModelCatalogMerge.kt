package com.nuvio.tv.ui.screens.home

import android.util.Log
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.stableKey
import com.nuvio.tv.domain.model.isHomeRequestEligible
import com.nuvio.tv.domain.model.MetaPreview

/**
 * Merges a freshly fetched page 1 into the row that is already on screen.
 *
 * Returns true when the row has been dealt with here, false when the caller should just replace
 * it.  Three outcomes, in order:
 *
 *  - **nothing changed**: keep the row, and with it the pages the user has already paginated in;
 *  - **a pure prepend**: the addon put items in front and what follows still matches the head of
 *    the row, in order.  Nothing disappears and no card changes identity, so this is applied
 *    straight away even while the row holds focus.  The pagination window moves by the same
 *    amount, otherwise the next page would re-serve items the row already has;
 *  - **a real restructuring**: reorder, removal or turnover.  Rebuilding drops the cards under
 *    the focus ring, so the row the user has focus on is left alone and picked up on a later
 *    pass, once focus has moved on.
 */
internal fun HomeViewModel.mergeRefreshedCatalogRow(
    key: String,
    fresh: CatalogRow,
    /** True when the user asked for the refresh, in which case seeing the change wins over
     *  keeping their place in the row they happen to be on. */
    requestedByUser: Boolean = false,
    /** True when poster URLs may have changed (e.g. custom poster pattern update).
     *  Forces a full row replacement even if IDs haven't changed. */
    forceReplace: Boolean = false
): Boolean {
    val current = readCatalogRow(key) ?: return false
    if (current.items.isEmpty()) return false
    if (fresh.items.isEmpty()) return true
    if (forceReplace) return false

    val identity = { item: com.nuvio.tv.domain.model.MetaPreview -> item.apiType + ":" + item.id }
    val currentIds = current.items.map(identity)
    val freshIds = fresh.items.map(identity)

    if (freshIds == currentIds.take(freshIds.size)) {
        return true
    }

    val existing = currentIds.toHashSet()
    val added = fresh.items.takeWhile { identity(it) !in existing }
    val rest = freshIds.drop(added.size)
    val isPrepend = added.isNotEmpty() && rest.isNotEmpty() &&
        rest.size <= currentIds.size &&
        rest.indices.all { rest[it] == currentIds[it] }

    val focusedRowKey = liveFocusedRowKey
    val rowHasFocus = focusedRowKey != null && focusedRowKey == fresh.stableKey()

    if (isPrepend) {
        // Nothing is removed and every card already on screen keeps its key, so the focused card
        // only shifts along and its node is reused. That holds in the modern layout, which keeps
        // the whole row; the others cut it at a fixed length, where the focused card can be
        // pushed past the cut and no key brings back a card that has left the list.
        if (!requestedByUser && rowHasFocus && _uiState.value.homeLayout != HomeLayout.MODERN) {
            return true
        }
        val shiftedSkip = if (current.supportsSkip && current.nextSkip > 0) {
            current.nextSkip + added.size
        } else {
            current.nextSkip
        }
        replaceCatalogRow(key, current.copy(items = added + current.items, nextSkip = shiftedSkip))
        Log.d(
            HomeViewModel.TAG,
            "Home catalog refresh: +${added.size} item(s) catalogId=${fresh.catalogId}"
        )
        onCatalogRowItemsChanged(key)
        return true
    }

    // The row was restructured. Rebuilding it drops the cards under the focus ring, so leave the
    // focused row alone and pick it up once focus has moved on.
    return rowHasFocus && !requestedByUser
}


internal fun HomeViewModel.refreshVisibleCatalogsPipeline(requestedByUser: Boolean = false, forceReplace: Boolean = false) {
    val loadedKeys = synchronized(catalogStateLock) { catalogsMap.keys.toSet() }
    if (loadedKeys.isEmpty()) return

    val toRefresh = addonsCache.flatMap { addon ->
        addon.catalogs
            .filter { catalog ->
                catalog.isHomeRequestEligible() && catalogKey(
                    addonId = addon.id,
                    type = catalog.apiType,
                    catalogId = catalog.id
                ) in loadedKeys
            }
            .map { catalog -> addon to catalog }
    }
    if (toRefresh.isEmpty()) return

    Log.d(HomeViewModel.TAG, "Refreshing ${toRefresh.size} home catalogs in place")
    val generation = catalogLoadGeneration
    pendingCatalogLoads += toRefresh.size
    toRefresh.forEach { (addon, catalog) ->
        loadCatalogPipeline(addon, catalog, generation, isRefresh = true, requestedByUser = requestedByUser, forceReplace = forceReplace)
    }
}
