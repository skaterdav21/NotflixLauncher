package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

private const val SETTLE_MS = 500L

/**
 * Reads Discover's rows again when their titles change, while at least one of them is switched on. Changes that arrive
 * while a film plays or another app is in front wait, and any number of them count as one.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal fun HomeViewModel.observeBuiltInRowChangesPipeline() {
    viewModelScope.launch {
        combine(builtInCatalogs.addons, layoutPreferenceDataStore.disabledHomeCatalogKeys) { addons, _ -> addons }
            .debounce(SETTLE_MS)
            .map { addons -> addons.filter { enabledHomeCatalogs(it).isNotEmpty() } }
            .distinctUntilChanged()
            .flatMapLatest { addons ->
                addons.map { addon ->
                    builtInCatalogs.rowChanges(addon.id).conflate().map {
                        BackgroundWork.awaitIdle()
                        addon
                    }
                }.merge()
            }
            .collect { addon ->
                enabledHomeCatalogs(addon).forEach { catalog ->
                    loadCatalogPipeline(addon, catalog, catalogLoadGeneration, isRefresh = true, forceReplace = true)
                }
            }
    }
}

private fun HomeViewModel.enabledHomeCatalogs(addon: Addon): List<CatalogDescriptor> = addon.catalogs.filter { catalog ->
    catalog.shouldShowOnHome() && !isCatalogDisabled(
        addonBaseUrl = addon.baseUrl,
        addonId = addon.id,
        type = catalog.apiType,
        catalogId = catalog.id,
        catalogName = catalog.name
    )
}
