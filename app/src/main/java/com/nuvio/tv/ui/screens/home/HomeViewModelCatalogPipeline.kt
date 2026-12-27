package com.nuvio.tv.ui.screens.home

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.Collection
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.catalogRowStableKey
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.legacyKey
import com.nuvio.tv.domain.model.mergeCatalogPage
import com.nuvio.tv.domain.model.nextCatalogSkip
import com.nuvio.tv.domain.model.skipStep
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.model.isSeriesLikeType
import com.nuvio.tv.domain.model.supportsExtra
import com.nuvio.tv.domain.model.isHomeRequestEligible
import com.nuvio.tv.domain.model.requiredExtraDefaults
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PLACEHOLDER_IMAGE_URL
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import com.nuvio.tv.core.util.filterReleasedItems
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class CatalogUpdateResult(
    val displayRows: List<CatalogRow>,
    val heroItems: List<com.nuvio.tv.domain.model.MetaPreview>,
    val gridItems: List<GridItem>,
    val fullRows: List<CatalogRow>
)

internal class OpeningCatalogLoad(val keys: List<String>) {
    val completed = mutableSetOf<String>()
    val fresh = mutableMapOf<String, CatalogRow>()
    val provisional = mutableSetOf<String>()
    var cacheKey: HomeOpeningCatalogCache.Key? = null
}

private fun HomeViewModel.startOpeningCatalogLoad(
    eager: List<Pair<Addon, CatalogDescriptor>>,
    generation: Long,
    signature: String,
    showSnapshot: Boolean
) {
    val cache = openingCatalogCache ?: return
    if (!cache.isEnabled()) return
    val keys = eager.asSequence()
        .filterNot { (addon, _) -> ServerCatalog.isServerAddon(addon.baseUrl) }
        .map { (addon, catalog) -> catalogKey(addon.id, catalog.apiType, catalog.id) }
        .distinct().take(HomeOpeningCatalogCache.MAX_ROWS).toList()
    if (keys.isEmpty()) return
    val load = OpeningCatalogLoad(keys)
    openingCatalogLoad = load
    val profile = profileManager.activeProfileId.value
    val locale = com.nuvio.tv.LocaleCache.localeTag
    openingCatalogJob = viewModelScope.launch {
        val posterPattern = layoutPreferenceDataStore.customPosterUrlPattern.first()
        val posterScreens = layoutPreferenceDataStore.customPosterEnabledScreens.first()
        val cacheKey = cache.key(profile, listOf(
            signature, locale, keys, currentHeroCatalogKeys, _uiState.value.homeLayout,
            posterPattern, posterScreens.map { it.name }.sorted()
        ).joinToString("\n")) ?: return@launch
        if (generation != catalogLoadGeneration || profileManager.activeProfileId.value != profile) return@launch
        load.cacheKey = cacheKey
        saveOpeningCatalogLoad(load)
        if (showSnapshot) {
            // Let a fast catalog win without also parsing and publishing a provisional row.
            delay(400)
            if (openingCatalogLoad !== load || keys.all { it in load.completed }) return@launch
            val rows = cache.read(cacheKey)
            if (openingCatalogLoad !== load || generation != catalogLoadGeneration ||
                profileManager.activeProfileId.value != profile ||
                !cache.belongsToCurrentAccount(cacheKey)) return@launch
            for (row in rows) {
                val key = row.legacyKey()
                if (key !in keys || key in load.completed || readCatalogRow(key) != null) continue
                load.provisional.add(key)
                replaceCatalogRow(key, row)
            }
            if (load.provisional.isNotEmpty()) {
                Log.i(HomeViewModel.TAG, "Home opening snapshot used for ${load.provisional.size} rows")
                // The saved rows are ready to show: don't keep holding Home back for the network.
                if (startupFlushHold) releaseStartupFlushHoldAndFlush(reason = "opening snapshot")
                else scheduleUpdateCatalogRows()
            }
        }
    }
}

private fun HomeViewModel.saveOpeningCatalogLoad(load: OpeningCatalogLoad) {
    val cache = openingCatalogCache ?: return
    val key = load.cacheKey ?: return
    if (openingCatalogLoad !== load || load.keys.any { it !in load.completed } ||
        load.provisional.isNotEmpty() || profileManager.activeProfileId.value != key.profileId) return
    val rows = load.keys.mapNotNull(load.fresh::get)
    openingCatalogLoad = null
    // On a network failure leave the last successful disk copy for the next attempt.
    if (rows.isNotEmpty()) {
        openingCatalogWriteJob = viewModelScope.launch {
            // Keep persistence away from first draw and the first set of poster requests.
            delay(2_500)
            if (profileManager.activeProfileId.value == key.profileId) cache.write(key, rows)
        }
    }
}

@OptIn(FlowPreview::class)
internal fun HomeViewModel.observeCollectionsPipeline() {
    viewModelScope.launch {
        profileManager.activeProfileId.collectLatest { capturedProfile ->
            var emittedInitial = false
            combine(collectionsDataStore.collections, builtInCatalogs.collections) { saved, builtIn -> saved + builtIn }
                .distinctUntilChanged()
                .debounce {
                    if (!emittedInitial || _uiState.value.notflixPresentationActive) {
                        emittedInitial = true
                        0L
                    } else {
                        300L
                    }
                }
                .collectLatest { collections ->
                    if (profileManager.activeProfileId.value == capturedProfile) {
                        // Deduplicate by collection ID (keep last occurrence) to prevent
                        // duplicate LazyColumn keys when users import overlapping collections.
                        val deduplicated = collections.associateBy { it.id }.values.toList()
                        if (deduplicated == collectionsCache && notflixCollectionsProfile == capturedProfile) return@collectLatest
                        // Official flow, scoped by its captured profile; never publish an old profile's emission.
                        collectionsCache = deduplicated
                        notflixCollectionsProfile = capturedProfile
                        configureNotflixCollectionRows()
                        rebuildCatalogOrder(addonsCache)
                        scheduleUpdateCatalogRows()
                    }
                }
        }
    }
}

private data class LiveRowsInput(
    val rows: List<Pair<String, String>>,
    val vodKeys: Set<String>,
    val empty: Set<String>,
    val vod: Map<String, CatalogRow>
)

/** Live TV, Sports and On Demand rows added from Reorder Home Catalogs. */
@OptIn(FlowPreview::class)
internal fun HomeViewModel.observeLiveRowsPipeline() {
    homeLiveRows.keepPlaces()
    viewModelScope.launch {
        kotlinx.coroutines.flow.combine(
            homeLiveRows.shownRows, homeLiveRows.names, homeLiveRows.emptyRowIds, homeLiveRows.vodRows
        ) { rows, names, empty, vod ->
            LiveRowsInput(
                rows = rows.map { it.key to (names[it.id] ?: it.title) },
                vodKeys = rows.filter { it.isPosterRow }.mapTo(HashSet()) { it.key },
                empty = rows.filter { it.id in empty }.mapTo(HashSet()) { it.key },
                // On Demand rows under the row's own name (renaming it on Home renames it here).
                vod = rows.mapNotNull { r -> vod[r.id]?.let { r.key to it.copy(catalogName = names[r.id] ?: it.catalogName) } }.toMap()
            )
        }
            .distinctUntilChanged()
            .debounce(300)
            .collectLatest { input ->
                val orderChanged = input.rows.map { it.first } != liveRowsCache.map { it.first }
                liveRowsCache = input.rows
                vodRowKeys = input.vodKeys
                emptyLiveRowKeys = input.empty
                vodRowsCache = input.vod
                if (orderChanged) rebuildCatalogOrder(addonsCache)
                scheduleUpdateCatalogRows()
            }
    }
}

internal fun HomeViewModel.loadHomeCatalogOrderPreferencePipeline() {
    viewModelScope.launch {
        layoutPreferenceDataStore.homeCatalogOrderKeys.collectLatest { keys ->
            if (keys == homeCatalogOrderKeys) return@collectLatest
            homeCatalogOrderKeys = keys
            _uiState.update { it.copy(homeCatalogOrderKeys = keys) }
            rebuildCatalogOrder(addonsCache)
            scheduleUpdateCatalogRows()
        }
    }
}

internal fun HomeViewModel.loadFollowAddonsOrderPipeline() {
    viewModelScope.launch {
        layoutPreferenceDataStore.followAddonsOrder.collectLatest { enabled ->
            if (enabled == followAddonsOrderEnabled) return@collectLatest
            followAddonsOrderEnabled = enabled
            rebuildCatalogOrder(addonsCache)
            scheduleUpdateCatalogRows()
        }
    }
}

internal fun HomeViewModel.loadDisabledHomeCatalogPreferencePipeline() {
    viewModelScope.launch {
        layoutPreferenceDataStore.disabledHomeCatalogKeys.collectLatest { keys ->
            val newKeys = keys.toSet()
            if (newKeys == disabledHomeCatalogKeys) return@collectLatest
            disabledHomeCatalogKeys = newKeys
            _uiState.update { it.copy(disabledHomeCatalogKeys = newKeys) }
            rebuildCatalogOrder(addonsCache)
            if (addonsCache.isNotEmpty()) {
                loadAllCatalogsPipeline(addonsCache)
            } else {
                scheduleUpdateCatalogRows()
            }
        }
    }
}

internal fun HomeViewModel.loadCustomCatalogTitlesPipeline() {
    viewModelScope.launch {
        layoutPreferenceDataStore.customCatalogTitles.collectLatest { titles ->
            if (titles == customCatalogTitles) return@collectLatest
            customCatalogTitles = titles
            scheduleUpdateCatalogRows()
        }
    }
}

internal fun HomeViewModel.observeTmdbSettingsPipeline() {
    viewModelScope.launch {
        tmdbSettingsDataStore.settings
            .collectLatest { settings ->
                val settingsChanged = currentTmdbSettings != settings
                val languageChanged = currentTmdbSettings.language != settings.language
                currentTmdbSettings = settings
                val tmdbEnabledForLayout = settings.enabled &&
                    (_uiState.value.notflixPresentationActive || _uiState.value.homeLayout != HomeLayout.MODERN || settings.modernHomeEnabled)
                val enrichEnabled = tmdbEnabledForLayout || externalMetaPrefetchEnabled
                if (_uiState.value.heroEnrichmentEnabled != enrichEnabled) {
                    _uiState.update { it.copy(heroEnrichmentEnabled = enrichEnabled) }
                }
                if (languageChanged) {
                    if (_uiState.value.notflixPresentationActive) {
                        tmdbEnrichFocusJob?.cancel()
                        adjacentItemPrefetchJob?.cancel()
                        pendingTmdbEnrichItemId = null
                        pendingAdjacentPrefetchItemId = null
                        setEnrichingItemId(null)
                        enrichmentMergedIds.clear()
                    }
                    // Allow re-enrichment with the updated TMDB metadata selection on next focus.
                    prefetchedTmdbIds.clear()
                    prefetchedExternalMetaIds.clear()
                    _enrichedPreviews.value = emptyMap()
                    _lastEnrichedPreview.value = null
                    clearEnrichmentFailures()
                }
                if (settingsChanged) {
                    scheduleUpdateCatalogRows()
                }
            }
    }
}

@OptIn(FlowPreview::class)
internal fun HomeViewModel.observeInstalledAddonsPipeline() {
    viewModelScope.launch {
        combine(
            addonRepository.getInstalledAddons(),
            addonRepository.installedAddonsLoaded,
            serverCatalog.addons,
            builtInCatalogs.addons
        ) { installed, installedLoaded, servers, builtIn ->
            (installed.enabledAddons() + servers + builtIn) to installedLoaded
        }
            .distinctUntilChanged()
            .collectLatest { (addons, installedLoaded) ->
                if (addons.isEmpty() && !installedLoaded) return@collectLatest
                addonsCache = addons
                configureNotflixCollectionRows()
                loadAllCatalogsPipeline(addons, installedAddonsLoaded = installedLoaded)
            }
    }
}

internal suspend fun HomeViewModel.loadAllCatalogsPipeline(
    addons: List<Addon>,
    forceReload: Boolean = false,
    installedAddonsLoaded: Boolean = addonRepository.installedAddonsLoaded.value
) {
    val signature = buildHomeCatalogLoadSignature(addons)
    val hasActiveLoads = synchronized(activeCatalogLoadJobs) { activeCatalogLoadJobs.any { it.isActive } }
    if (!forceReload &&
        signature == activeCatalogLoadSignature &&
        (hasActiveLoads || hasAnyCatalogRows())
    ) {
        return
    }

    // currentHeroCatalogKeys is otherwise only filled by the layout preference
    // collector, a separate coroutine with no ordering guarantee against this
    // load. If it hasn't emitted yet, the hero-only catalogs are left out below
    // and the hero falls back to whichever catalog answered first. Read the
    // saved hero sources before loading so the hero only ever renders its own.
    currentHeroCatalogKeys = layoutPreferenceDataStore.heroCatalogSelections.first()

    activeCatalogLoadSignature = signature
    catalogsLoadInProgress = true
    if (forceReload) {
        catalogRepository.clearPrefetchedCatalogs()
    }
    startupFlushDeadlineJob?.cancel()
    startupFlushDeadlineJob = null
    startupFirstSuccessFlushJob?.cancel()
    startupFirstSuccessFlushJob = null
    startupFlushHold = false
    cancelPendingCatalogUpdate()
    // A full load leaves every catalog fresh, so the next return to Home has nothing to do.
    lastHomeCatalogRefreshAtMs = android.os.SystemClock.elapsedRealtime()
    catalogLoadGeneration += 1
    val generation = catalogLoadGeneration
    synchronized(catalogStateLock) { notflixCatalogLedger.begin(generation) }
    _uiState.update { it.copy(notflixCatalog = it.notflixCatalog.copy(configured = false)) }
    cancelInFlightCatalogLoads()
    discardOpeningCatalogLoad()
    pendingCatalogLoads = 0
    catalogsFailure.value = null

    // On reload (not first load), keep existing UI data visible while new
    // catalogs load in the background to avoid a flash of empty content.
    val isReload = _uiState.value.catalogRows.isNotEmpty() || _uiState.value.homeRows.isNotEmpty()
    if (!isReload) {
        hasPublishedInitialModernPresentation = false
        _uiState.update { it.copy(isLoading = true, error = null, installedAddonsCount = addons.size) }
        synchronized(catalogStateLock) {
            catalogOrder.clear()
        }
        clearCatalogData()
    } else {
        _uiState.update { it.copy(error = null, installedAddonsCount = addons.size) }
    }
    posterStatusReconcileJob?.cancel()
    reconcilePosterStatusObserversPipeline(emptyList())
    _fullCatalogRows.value = emptyList()
    hasRenderedFirstCatalog = false
    firstCatalogRenderPending = false
    catalogUpdateComputing = false
    catalogUpdateDirty = false
    catalogUpdateDirtyImmediate = false
    trailerPreviewLoadingIds.clear()
    trailerPreviewNegativeCache.clear()
    trailerPreviewUrlsState.clear()
    trailerPreviewAudioUrlsState.clear()
    trailerPreviewYoutubeKeys.clear()
    activeTrailerPreviewItemId = null
    trailerPreviewRequestVersion = 0L
    prefetchedExternalMetaIds.clear()
    externalMetaPrefetchInFlightIds.clear()
    externalMetaPrefetchJob?.cancel()
    pendingExternalMetaPrefetchItemId = null
    prefetchedTmdbIds.clear()
    tmdbEnrichFocusJob?.cancel()
    pendingTmdbEnrichItemId = null
    clearEnrichmentFailures()
    lastHeroEnrichmentSignature = null
    lastHeroEnrichedItems = emptyList()
    heroItemOrder = emptyList()

    try {
        if (addons.isEmpty()) {
            synchronized(catalogStateLock) { notflixCatalogLedger.configure(generation, emptyList()) }
            _uiState.update { it.copy(notflixCatalog = NotflixCatalogSnapshot(
                profileManager.activeProfileId.value, generation, true)) }

            catalogsLoadInProgress = false
            if (installedAddonsLoaded) {
                _uiState.update { it.copy(isLoading = false, error = appContext.getString(R.string.home_empty_no_sources_title)) }
            }
            return
        }

        rebuildCatalogOrder(addons)

        // Hero has its own catalog sources (heroCatalogKeys) configured
        // independently in Layout Settings.  When the user has explicitly
        // selected hero catalogs, load those even if they are disabled from
        // home rows.  When no hero catalogs are selected, the hero simply
        // piggybacks on whatever home catalogs are loaded — if none are
        // loaded, the hero has no data and won't render.
        val heroCatalogSet = currentHeroCatalogKeys.toSet()
        val hasHeroSelections = heroCatalogSet.isNotEmpty()

        if (isCatalogOrderEmpty() && !hasHeroSelections) {
            synchronized(catalogStateLock) { notflixCatalogLedger.configure(generation, emptyList()) }
            _uiState.update { it.copy(notflixCatalog = NotflixCatalogSnapshot(
                profileManager.activeProfileId.value, generation, true)) }

            catalogsLoadInProgress = false
            if (installedAddonsLoaded) {
                _uiState.update { it.copy(isLoading = false, error = appContext.getString(R.string.home_error_no_catalog_addons)) }
            }
            return
        }

        val (catalogsToLoad, heroOnlyCatalogs) = collectHomeCatalogsToLoad(
            addons = addons,
            disabledHomeCatalogKeys = disabledHomeCatalogKeys,
            heroCatalogKeys = heroCatalogSet
        )

        val allCatalogsToLoad = catalogsToLoad + heroOnlyCatalogs
        if (allCatalogsToLoad.isEmpty()) {
            synchronized(catalogStateLock) { notflixCatalogLedger.configure(generation, emptyList()) }
            _uiState.update { it.copy(notflixCatalog = NotflixCatalogSnapshot(
                profileManager.activeProfileId.value, generation, true)) }

            // No home catalogs and no hero catalogs to load —
            // but collections may still exist to render.
            catalogsLoadInProgress = false
            if (hasCatalogOrderEntries()) {
                scheduleUpdateCatalogRows()
            } else if (installedAddonsLoaded) {
                _uiState.update { it.copy(isLoading = false, error = appContext.getString(R.string.home_error_no_catalog_addons)) }
            }
            return
        }

        // ── Lazy loading: split into eager and deferred ──
        val heroOnlyKeys = heroOnlyCatalogs.map { (addon, catalog) ->
            catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
        }.toSet()

        // Build display title helper (respects custom titles)
        val titlesSnapshot = customCatalogTitles
        val showTypeSuffix = _uiState.value.catalogTypeSuffixEnabled
        val strTypeMovie = appContext.getString(R.string.type_movie)
        val strTypeSeries = appContext.getString(R.string.type_series)
        fun displayTitle(addon: Addon, catalog: CatalogDescriptor): String {
            val key = catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
            val custom = titlesSnapshot[key]
            val baseName = if (!custom.isNullOrBlank()) custom else catalog.name
            val catalogName = baseName.replaceFirstChar { it.uppercase() }
            if (!showTypeSuffix || builtInCatalogs.skipsTypeSuffix(addon.id)) return catalogName
            val typeLabel = when (catalog.apiType.lowercase()) {
                "movie" -> strTypeMovie.ifBlank { catalog.apiType.replaceFirstChar { it.uppercase() } }
                "series" -> strTypeSeries.ifBlank { catalog.apiType.replaceFirstChar { it.uppercase() } }
                else -> catalog.apiType.replaceFirstChar { it.uppercase() }
            }
            return "$catalogName - $typeLabel"
        }

        // Determine which home catalogs to load eagerly vs lazily.
        // Grid layout loads all catalogs eagerly since it doesn't support
        // placeholder shimmer rows — all content must be available upfront.
        // Wait for layout preferences if not yet ready, to avoid wrong eager/lazy split.
        if (!_uiState.value.layoutPreferencesReady) {
            _uiState.first { it.layoutPreferencesReady }
        }
        if (generation != catalogLoadGeneration) return
        val currentHomeLayout = _uiState.value.homeLayout
        val isGridLayout = currentHomeLayout == HomeLayout.GRID
        val (eagerHomeCatalogs, lazyHomeCatalogs) = splitEagerHomeCatalogs(
            catalogsToLoad = catalogsToLoad,
            heroCatalogKeys = heroCatalogSet,
            homeLayout = currentHomeLayout
        )

        // Build placeholder descriptors for lazy catalogs
        synchronized(catalogStateLock) {
            pendingLazyCatalogs.clear()
            placeholderDescriptors.clear()
        }
        lazyLoadRequestedKeys.clear()

        (eagerHomeCatalogs + lazyHomeCatalogs).forEach { (addon, catalog) ->
            val key = catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
            synchronized(catalogStateLock) {
                placeholderDescriptors.add(
                    HomeViewModel.PlaceholderDescriptor(
                        catalogKey = key,
                        addonId = addon.id,
                        addonName = addon.displayName,
                        addonBaseUrl = addon.baseUrl,
                        catalogId = catalog.id,
                        catalogName = catalog.name,
                        apiType = catalog.apiType,
                        displayTitle = displayTitle(addon, catalog)
                    )
                )
            }
        }

        synchronized(catalogStateLock) {
            notflixCatalogLedger.configure(generation, (eagerHomeCatalogs + lazyHomeCatalogs).map { (addon, catalog) ->
                NotflixCatalogLedger.Descriptor(
                    catalogKey(addon.id, catalog.apiType, catalog.id), displayTitle(addon, catalog),
                    catalogRowStableKey(addon.id, addon.baseUrl, catalog.apiType, catalog.id)
                )
            })
        }
        lazyHomeCatalogs.forEach { (addon, catalog) ->
            val key = catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
            synchronized(catalogStateLock) {
                pendingLazyCatalogs[key] = addon to catalog
            }
        }

        Log.d(HomeViewModel.TAG,
            "Lazy loading: eager=${eagerHomeCatalogs.size} lazy=${lazyHomeCatalogs.size}"
        )

        val eagerCatalogs = eagerHomeCatalogs + heroOnlyCatalogs
        val shouldHoldStartupFlush = !isReload && !forceReload && !isGridLayout && eagerCatalogs.isNotEmpty()
        startupFlushHold = shouldHoldStartupFlush
        pendingCatalogLoads += eagerCatalogs.size
        startOpeningCatalogLoad(eagerCatalogs, generation, signature, showSnapshot = !isReload)
        eagerCatalogs.forEach { (addon, catalog) ->
            val key = catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
            loadCatalogPipeline(
                addon = addon,
                catalog = catalog,
                generation = generation,
                bypassPrefetch = forceReload,
                isHeroOnly = key in heroOnlyKeys
            )
        }

        if (!shouldHoldStartupFlush && pendingCatalogLoads > 0) {
            // Immediately schedule an update so placeholder rows appear in the UI
            // while catalogs are still loading.
            scheduleUpdateCatalogRows()
        }

        // Safety deadline: if catalogs trickle in slowly (e.g., slow addons),
        // release the startup hold and ensure the user sees whatever content is
        // available within a reasonable window, even if not all catalogs have completed yet.
        if (shouldHoldStartupFlush && startupFlushHold) {
            startupFlushDeadlineJob = viewModelScope.launch {
                delay(HomeViewModel.STARTUP_FLUSH_DEADLINE_MS)
                if (generation != catalogLoadGeneration) return@launch
                releaseStartupFlushHoldAndFlush(reason = "safety deadline", fromDeadline = true)
            }
        }
    } catch (e: CancellationException) {
        if (generation == catalogLoadGeneration && pendingCatalogLoads == 0) {
            catalogsLoadInProgress = false
        }
        throw e
    } catch (e: Exception) {
        startupFlushHold = false
        startupFlushDeadlineJob?.cancel()
        startupFlushDeadlineJob = null
        startupFirstSuccessFlushJob?.cancel()
        startupFirstSuccessFlushJob = null
        catalogsLoadInProgress = false
        _uiState.update { it.copy(isLoading = false, error = e.message.orEmpty()) }
    }
}

internal fun HomeViewModel.releaseStartupFlushHoldAndFlush(
    reason: String,
    fromDeadline: Boolean = false,
    fromFirstSuccessWindow: Boolean = false
) {
    val wasHolding = startupFlushHold
    startupFlushHold = false
    if (!fromDeadline) {
        startupFlushDeadlineJob?.cancel()
    }
    startupFlushDeadlineJob = null
    if (!fromFirstSuccessWindow) {
        startupFirstSuccessFlushJob?.cancel()
    }
    startupFirstSuccessFlushJob = null
    if (pendingCatalogLoads > 0 && wasHolding) {
        Log.d(HomeViewModel.TAG, "Startup flush ($reason): pending=$pendingCatalogLoads — forcing UI update")
        scheduleUpdateCatalogRows(immediate = true)
    }
}

/**
 * Additively loads hero-selected catalogs that are not already in [catalogsMap].
 * Unlike [loadAllCatalogsPipeline] this does NOT clear existing state — it only
 * fills in missing hero catalog data so the hero section can render.
 *
 * Called from the presentation pipeline when [currentHeroCatalogKeys] arrives
 * after the initial catalog load (the layout-preferences collector runs
 * independently of the load and can emit after it starts).
 */
internal fun HomeViewModel.loadHeroCatalogsPipeline() {
    val heroCatalogKeys = currentHeroCatalogKeys
    if (heroCatalogKeys.isEmpty() || addonsCache.isEmpty()) return

    val heroCatalogSet = heroCatalogKeys.toSet()
    val alreadyLoadedKeys = snapshotCatalogKeys()
    val missingHeroKeys = heroCatalogSet - alreadyLoadedKeys
    if (missingHeroKeys.isEmpty()) {
        // All hero catalogs already loaded — just refresh presentation
        scheduleUpdateCatalogRows()
        return
    }

    val heroToLoad = addonsCache.flatMap { addon ->
        addon.catalogs
            .filter { catalog ->
                val key = catalogKey(addonId = addon.id, type = catalog.apiType, catalogId = catalog.id)
                key in missingHeroKeys &&
                    catalog.isHomeRequestEligible()
            }
            .map { catalog -> addon to catalog }
    }

    if (heroToLoad.isEmpty()) {
        scheduleUpdateCatalogRows()
        return
    }

    val generation = catalogLoadGeneration
    pendingCatalogLoads += heroToLoad.size
    heroToLoad.forEach { (addon, catalog) ->
        val isHomeRow = catalog.shouldShowOnHome() && !isHomeCatalogDisabled(
            disabledHomeCatalogKeys = disabledHomeCatalogKeys,
            addonBaseUrl = addon.baseUrl,
            addonId = addon.id,
            type = catalog.apiType,
            catalogId = catalog.id,
            catalogName = catalog.name
        )
        loadCatalogPipeline(addon, catalog, generation, isHeroOnly = !isHomeRow)
    }
}

internal fun HomeViewModel.loadCatalogPipeline(
    addon: Addon,
    catalog: CatalogDescriptor,
    generation: Long,
    /** True only for the ON_RESUME refresh, where a row already on screen must be merged into. */
    isRefresh: Boolean = false,
    requestedByUser: Boolean = false,
    forceReplace: Boolean = false,
    bypassPrefetch: Boolean = false,
    isHeroOnly: Boolean = false
) {
    val startedProfileId = profileManager.activeProfileId.value
    val key = catalogKey(
        addonId = addon.id,
        type = catalog.apiType,
        catalogId = catalog.id
    )
    val loadJob = viewModelScope.launch {
        var hasCountedCompletion = false
        val currentJob = coroutineContext[Job]
        if (currentJob != null) {
            synchronized(catalogStateLock) {
                inFlightCatalogLoadJobsByKey.getOrPut(key) { mutableSetOf() }.add(currentJob)
            }
        }
        try {
            catalogLoadSemaphore.withPermit {
                if (generation != catalogLoadGeneration) return@withPermit
                synchronized(catalogStateLock) {
                    notflixCatalogLedger.outcome(generation, catalogKey(addon.id, catalog.apiType, catalog.id), NotflixRowPhase.PENDING)
                }
                val supportsSkip = catalog.supportsExtra("skip")
                val skipStep = catalog.skipStep()
                Log.d(
                    HomeViewModel.TAG,
                    "Loading home catalog addonId=${addon.id} addonName=${addon.name} type=${catalog.apiType} catalogId=${catalog.id} catalogName=${catalog.name} supportsSkip=$supportsSkip skipStep=$skipStep"
                )
                catalogRepository.getCatalog(
                    addonBaseUrl = addon.baseUrl,
                    addonId = addon.id,
                    addonName = addon.displayName,
                    catalogId = catalog.id,
                    catalogName = catalog.name,
                    type = catalog.apiType,
                    skip = 0,
                    skipStep = skipStep,
                    extraArgs = catalog.requiredExtraDefaults(),
                    supportsSkip = supportsSkip,
                    bypassPrefetch = bypassPrefetch || isRefresh
                ).collect { result ->
                    if (generation != catalogLoadGeneration) return@collect
                    when (result) {
                        is NetworkResult.Success -> {
                            val previousRow = if (isRefresh) readCatalogRow(key) else null
                            synchronized(catalogStateLock) {
                                if (!isRefresh || !mergeRefreshedCatalogRow(key, result.data, requestedByUser, forceReplace)) {
                                    replaceCatalogRow(key, result.data)
                                }
                                notflixCatalogLedger.outcome(generation, key, NotflixRowPhase.READY)
                            }
                            val rowChanged = !isRefresh || readCatalogRow(key) !== previousRow
                            openingCatalogLoad?.let { load ->
                                if (key in load.keys) {
                                    load.completed.add(key)
                                    load.provisional.remove(key)
                                    if (result.data.items.isNotEmpty()) openingCatalogCache?.let {
                                        load.fresh[key] = it.boundedRow(result.data)
                                    }
                                    saveOpeningCatalogLoad(load)
                                }
                            }
                            if (rowChanged) {
                                // Trigger MDBList batch for newly loaded catalog data.
                                onCatalogRowItemsChanged(key)
                            }
                            // Remove placeholder descriptor now that real data is available
                            synchronized(catalogStateLock) {
                                placeholderDescriptors.removeAll { it.catalogKey == key }
                            }
                            if (!hasCountedCompletion) {
                                pendingCatalogLoads = (pendingCatalogLoads - 1).coerceAtLeast(0)
                                hasCountedCompletion = true
                            }
                            Log.d(
                                HomeViewModel.TAG,
                                "Home catalog loaded addonId=${addon.id} type=${catalog.apiType} catalogId=${catalog.id} items=${result.data.items.size} pending=$pendingCatalogLoads"
                            )
                            val wasHolding = startupFlushHold
                            if (pendingCatalogLoads == 0) {
                                catalogsLoadInProgress = false
                                startupFlushHold = false
                                startupFlushDeadlineJob?.cancel()
                                startupFlushDeadlineJob = null
                                startupFirstSuccessFlushJob?.cancel()
                                startupFirstSuccessFlushJob = null
                            }
                            if (isRefresh && !rowChanged && !wasHolding) {
                                return@collect
                            }
                            // Batch updates: flush immediately when all eager catalogs
                            // finish, hold until a bounded window after the first non-empty
                            // success during cold start, and schedule throttled progressive
                            // updates once the hold is inactive.
                            if (pendingCatalogLoads == 0) {
                                scheduleUpdateCatalogRows()
                            } else if (startupFlushHold) {
                                if (result.data.items.isNotEmpty() && startupFirstSuccessFlushJob == null) {
                                    startupFirstSuccessFlushJob = viewModelScope.launch {
                                        delay(HomeViewModel.STARTUP_FLUSH_FIRST_SUCCESS_WINDOW_MS)
                                        if (generation != catalogLoadGeneration) return@launch
                                        releaseStartupFlushHoldAndFlush(
                                            reason = "first-success window",
                                            fromFirstSuccessWindow = true
                                        )
                                    }
                                }
                            } else {
                                scheduleUpdateCatalogRows()
                            }
                        }
                        is NetworkResult.Error -> {
                            openingCatalogLoad?.let { load ->
                                if (key in load.keys) {
                                    load.completed.add(key)
                                    if (load.provisional.remove(key)) removeCatalogRow(key)
                                    saveOpeningCatalogLoad(load)
                                }
                            }
                            // Remove placeholder on error so it doesn't show forever
                            synchronized(catalogStateLock) {
                                placeholderDescriptors.removeAll { it.catalogKey == key }
                                notflixCatalogLedger.outcome(generation, key, NotflixRowPhase.ERROR)
                            }
                            if (!hasCountedCompletion) {
                                pendingCatalogLoads = (pendingCatalogLoads - 1).coerceAtLeast(0)
                                hasCountedCompletion = true
                            }
                            catalogsFailure.value = result.message
                            Log.w(
                                HomeViewModel.TAG,
                                "Home catalog failed addonId=${addon.id} type=${catalog.apiType} catalogId=${catalog.id} code=${result.code} message=${result.message}"
                            )
                            if (pendingCatalogLoads == 0) {
                                catalogsLoadInProgress = false
                                startupFlushHold = false
                                startupFlushDeadlineJob?.cancel()
                                startupFlushDeadlineJob = null
                                startupFirstSuccessFlushJob?.cancel()
                                startupFirstSuccessFlushJob = null
                            }
                            // Same batching logic as success path.
                            if (pendingCatalogLoads == 0 || !startupFlushHold) {
                                scheduleUpdateCatalogRows()
                            }
                        }
                        NetworkResult.Loading -> {
                            /* Handled by individual row */
                        }
                    }
                }
            }
        } finally {
            val reQueueLazy = synchronized(catalogStateLock) {
                if (currentJob != null) {
                    val jobs = inFlightCatalogLoadJobsByKey[key]
                    if (jobs != null) {
                        jobs.remove(currentJob)
                        if (jobs.isEmpty()) inFlightCatalogLoadJobsByKey.remove(key)
                    }
                }
                if (!hasCountedCompletion && generation == catalogLoadGeneration) {
                    val otherLoadInFlight = inFlightCatalogLoadJobsByKey[key]?.any { it.isActive } == true
                    val canReQueue = coroutineContext.isActive &&
                        !isRefresh &&
                        !isHeroOnly &&
                        profileManager.activeProfileId.value == startedProfileId &&
                        _uiState.value.homeLayout != HomeLayout.GRID &&
                        key !in catalogsMap &&
                        !otherLoadInFlight &&
                        placeholderDescriptors.any { it.catalogKey == key }
                    if (canReQueue) {
                        pendingLazyCatalogs[key] = addon to catalog
                    } else if (!otherLoadInFlight) {
                        placeholderDescriptors.removeAll { it.catalogKey == key }
                    }
                    canReQueue
                } else {
                    false
                }
            }
            if (!hasCountedCompletion && generation == catalogLoadGeneration) {
                if (reQueueLazy) {
                    lazyLoadRequestedKeys.remove(key)
                }
                pendingCatalogLoads = (pendingCatalogLoads - 1).coerceAtLeast(0)
                hasCountedCompletion = true
                if (pendingCatalogLoads == 0) {
                    catalogsLoadInProgress = false
                    startupFlushHold = false
                    startupFlushDeadlineJob?.cancel()
                    startupFlushDeadlineJob = null
                    startupFirstSuccessFlushJob?.cancel()
                    startupFirstSuccessFlushJob = null
                    scheduleUpdateCatalogRows()
                } else if (!startupFlushHold) {
                    scheduleUpdateCatalogRows()
                }
            }
        }
    }
    registerCatalogLoadJob(loadJob)
}

internal fun HomeViewModel.loadMoreCatalogItemsPipeline(catalogId: String, addonId: String, type: String) {
    // An On Demand row set to show all its titles pages in from On Demand itself.
    if (addonId == com.nuvio.tv.livetv.ondemand.VodHomeIds.ADDON_ID) {
        com.nuvio.tv.livetv.ondemand.VodHomeIds.loadMore(catalogId)
        return
    }
    val key = catalogKey(addonId = addonId, type = type, catalogId = catalogId)
    val currentRow = readCatalogRow(key)

    if (currentRow == null) {
        return
    }
    // A short row (Performance Mode) shows what it already has before fetching more.
    if (_uiState.value.homeLayout == HomeLayout.MODERN && getTruncatedRowCacheEntry(key) != null) {
        shortRows.open(key)
        scheduleUpdateCatalogRows()
        return
    }

    if (currentRow.isLoading || !currentRow.hasMore) {
        return
    }
    if (key in _loadingCatalogs.value) {
        return
    }

    val addon = addonsCache.find { it.id == addonId } ?: return
    shortRows.open(key)
    updateCatalogRow(key) { it.copy(isLoading = true) }
    _loadingCatalogs.update { it + key }

    viewModelScope.launch {

        val nextSkip = currentRow.nextCatalogSkip()
        // Keep the extras the row was loaded with (e.g. a required genre default);
        // the next offset is passed as `skip`.
        val extraArgs = currentRow.extraArgs.filterKeys { !it.equals("skip", ignoreCase = true) }
        catalogRepository.getCatalog(
            addonBaseUrl = addon.baseUrl,
            addonId = addon.id,
            addonName = addon.displayName,
            catalogId = catalogId,
            catalogName = currentRow.catalogName,
            type = currentRow.apiType,
            skip = nextSkip,
            skipStep = currentRow.skipStep,
            extraArgs = extraArgs,
            supportsSkip = currentRow.supportsSkip
        ).collect { result ->
            when (result) {
                is NetworkResult.Success -> {
                    updateCatalogRow(key) { latestRow ->
                        val mergedRow = latestRow.mergeCatalogPage(result.data)
                        mergedRow
                    }
                    _loadingCatalogs.update { it - key }
                    scheduleUpdateCatalogRows()
                    onCatalogRowItemsChanged(key)
                }
                is NetworkResult.Error -> {
                    updateCatalogRow(key) { it.copy(isLoading = false) }
                    _loadingCatalogs.update { it - key }
                    scheduleUpdateCatalogRows()
                }
                NetworkResult.Loading -> { }
            }
        }
    }
}

internal suspend fun HomeViewModel.updateCatalogRowsPipeline() {
    val generation = catalogLoadGeneration
    val notflixVisit = notflixCollectionVisit.takeIf { _uiState.value.notflixPresentationActive }
    val profile = profileManager.activeProfileId.value
    fun stillCurrent() = notflixVisit == null ||
        (_uiState.value.notflixPresentationActive && notflixCollectionVisit == notflixVisit &&
            generation == catalogLoadGeneration && profileManager.activeProfileId.value == profile)
    val tmdbAvailable = tmdbAvailability.isEnabled()
    if (_uiState.value.ageTmdbKeyAvailable != tmdbAvailable) {
        _uiState.update { it.copy(ageTmdbKeyAvailable = tmdbAvailable) }
    }
    val (orderedKeys, catalogSnapshot, notflixCaptured) = synchronized(catalogStateLock) {
        val (order, data) = snapshotCatalogState()
        Triple(order, data, notflixCatalogLedger.snapshot(generation, profileManager.activeProfileId.value,
            data, _uiState.value.notflixCatalog))
    }
    val collectionsSnapshot = collectionsCache.associateBy { "collection_${it.id}" }
    val heroCatalogKeys = currentHeroCatalogKeys
    val heroDay = LocalDate.now().toEpochDay()
    val notflixBillboard = _uiState.value.notflixPresentationActive
    val currentLayout = _uiState.value.homeLayout
    val currentGridItems = _uiState.value.gridItems
    val heroSectionEnabled = _uiState.value.heroSectionEnabled
    val hideUnreleased = _uiState.value.hideUnreleasedContent
    val ageLimit = ageGate.currentLimit()
    val notflixKidsFastPath = _uiState.value.notflixPresentationActive &&
        com.nuvio.tv.core.profile.isKidsAgeLimit(ageLimit)
    val hiddenKeys = _uiState.value.hiddenTitleKeys
    val titlesSnapshot = customCatalogTitles

    val (displayRows, baseHeroItems, baseGridItems, fullRowsFiltered) = withContext(catalogUpdateComputeDispatcher) {
        suspend fun filterRowsForPresentation(rows: List<CatalogRow>): List<CatalogRow> {
            // Notflix Kids Home projects only its own TMDB Kids rows; skip filtering adult addon rows
            // so they never starve the shared AgeRatingResolver semaphore.
            if (notflixKidsFastPath) return emptyList()
            val ageFiltered = if (ageLimit == null) rows else rows.map { ageGate.filterRow(it) }
            return if (hiddenKeys.isEmpty()) ageFiltered else ageFiltered.map { it.filteredForHiddenTitles(hiddenKeys) }
        }

        val rawRows = orderedKeys.mapNotNull { key ->
            val row = catalogSnapshot[key] ?: return@mapNotNull null
            val custom = titlesSnapshot[key]
            if (!custom.isNullOrBlank()) row.copy(catalogName = custom) else row
        }
        val orderedRows = filterRowsForPresentation((if (hideUnreleased) {
            val today = LocalDate.now()
            rawRows.map { it.filterReleasedItems(today) }
        } else {
            rawRows
        }))
        val selectedHeroCatalogSet = heroCatalogKeys.toSet()
        val orderedKeySet = orderedKeys.toSet()
        val selectedHeroRows = if (selectedHeroCatalogSet.isNotEmpty()) {
            // Include hero catalogs from ordered rows
            val fromOrdered = orderedRows.filter { row ->
                val key = row.legacyKey()
                key in selectedHeroCatalogSet
            }
            // Also include hero catalogs loaded but not in catalog order
            // (e.g., catalogs disabled from home rows but selected for hero)
            val heroOnlyRows = selectedHeroCatalogSet
                .filter { it !in orderedKeySet }
                .mapNotNull { catalogSnapshot[it] }
            val heroOnlyFiltered = filterRowsForPresentation(if (hideUnreleased) {
                val today = LocalDate.now()
                heroOnlyRows.map { it.filterReleasedItems(today) }
            } else {
                heroOnlyRows
            })
            fromOrdered + heroOnlyFiltered
        } else {
            emptyList()
        }
        fun stableHeroCandidates(row: CatalogRow, candidates: kotlin.collections.Collection<MetaPreview>): List<MetaPreview> {
            return candidates.sortedWith(
                compareBy<MetaPreview> { stableHeroSortKey(row, it, heroDay) }
                    .thenBy { it.id }
            )
        }
        fun slotShuffled(rows: List<CatalogRow>, filter: (MetaPreview) -> Boolean, currentOrder: List<String>): List<MetaPreview> {
            val targetCount = 7
            val eligibleRows = rows.filter { row -> row.items.any(filter) }
            if (eligibleRows.isEmpty()) return emptyList()
            val totalCatalogs = eligibleRows.size
            val baseSlot = targetCount / totalCatalogs
            val remainder = targetCount % totalCatalogs
            val seen = mutableSetOf<String>()
            val result = mutableListOf<MetaPreview>()
            val leftovers = mutableListOf<ArrayDeque<MetaPreview>>()
            eligibleRows.forEachIndexed { index, row ->
                val slot = baseSlot + if (index < remainder) 1 else 0
                val existing = currentOrder.filter { id -> row.items.any { it.id == id } }
                val byId = row.items.filter(filter).associateBy { it.id }
                val ordered = existing.mapNotNull { byId[it] }
                val new = stableHeroCandidates(
                    row = row,
                    candidates = byId.values.filter { it.id !in existing }
                )
                val candidates = (ordered + new).distinctBy { it.id }
                var taken = 0
                val remaining = ArrayDeque<MetaPreview>()
                for (item in candidates) {
                    if (taken < slot && seen.add(item.id)) {
                        result += item
                        taken++
                    } else if (item.id !in seen) {
                        remaining.addLast(item)
                    }
                }
                if (remaining.isNotEmpty()) leftovers += remaining
            }
            // Redistribute any unfilled slots round-robin so sparse/empty catalogs never shrink the carousel.
            while (result.size < targetCount && leftovers.isNotEmpty()) {
                val iterator = leftovers.iterator()
                while (iterator.hasNext() && result.size < targetCount) {
                    val queue = iterator.next()
                    var picked: MetaPreview? = null
                    while (queue.isNotEmpty() && picked == null) {
                        val candidate = queue.removeFirst()
                        if (seen.add(candidate.id)) picked = candidate
                    }
                    if (picked != null) result += picked
                    if (queue.isEmpty()) iterator.remove()
                }
            }
            return result
        }

        val currentHeroOrder = if (heroItemOrderDay == heroDay) heroItemOrder else emptyList()
        // Notflix: poorly rated titles never reach the billboard.
        val recommendable: (MetaPreview) -> Boolean =
            if (notflixBillboard) ::isNotflixRecommendable else { _ -> true }

        val heroItemsFromSelectedCatalogs = slotShuffled(
            selectedHeroRows, { it.hasHeroArtwork() && recommendable(it) }, currentHeroOrder
        )
        val fallbackHeroItemsFromSelectedCatalogs = slotShuffled(
            selectedHeroRows, recommendable, currentHeroOrder
        )
        // When orderedRows is empty (all catalogs disabled), include any
        // hero-only loaded catalogs as fallback hero sources.
        val allHeroFallbackRows = if (orderedRows.isNotEmpty()) {
            orderedRows
        } else {
            val nonOrderedRows = catalogSnapshot.keys
                .filter { it !in orderedKeySet }
                .mapNotNull { catalogSnapshot[it] }
            filterRowsForPresentation(if (hideUnreleased) {
                val today = LocalDate.now()
                nonOrderedRows.map { it.filterReleasedItems(today) }
            } else {
                nonOrderedRows
            })
        }
        val fallbackHeroItemsWithArtwork = slotShuffled(
            allHeroFallbackRows, { it.hasHeroArtwork() && recommendable(it) }, currentHeroOrder
        )

        val computedHeroItems = when {
            heroItemsFromSelectedCatalogs.isNotEmpty() -> heroItemsFromSelectedCatalogs
            fallbackHeroItemsFromSelectedCatalogs.isNotEmpty() -> fallbackHeroItemsFromSelectedCatalogs
            selectedHeroCatalogSet.isNotEmpty() -> emptyList()
            fallbackHeroItemsWithArtwork.isNotEmpty() -> fallbackHeroItemsWithArtwork
            else -> emptyList()
        }

        val computedDisplayRows = orderedRows.map { row ->
            val key = row.legacyKey()
            val limit = if (currentLayout == HomeLayout.MODERN) shortRows.limit(key) else 24
            if (row.items.size > limit) {
                val cachedEntry = getTruncatedRowCacheEntry(key)
                if (cachedEntry != null && cachedEntry.sourceRow === row && cachedEntry.truncatedRow.items.size == limit) {
                    cachedEntry.truncatedRow
                } else {
                    val truncatedRow = row.copy(
                        items = row.items.take(limit),
                        hasMore = true,
                        // Modern Home only asks for more of a row that pages; a short one opens further either way.
                        supportsSkip = row.supportsSkip || currentLayout == HomeLayout.MODERN
                    )
                    putTruncatedRowCacheEntry(
                        key,
                        HomeViewModel.TruncatedRowCacheEntry(
                            sourceRow = row,
                            truncatedRow = truncatedRow
                        )
                    )
                    truncatedRow
                }
            } else {
                removeTruncatedRowCacheEntry(key)
                row
            }
        }

        CatalogUpdateResult(computedDisplayRows, computedHeroItems, emptyList(), orderedRows)
    }

    if (!stillCurrent()) return
    _fullCatalogRows.update { rows ->
        if (rows == fullRowsFiltered) rows else fullRowsFiltered
    }

    heroItemOrder = baseHeroItems.map { it.id }
    heroItemOrderDay = heroDay

    val computedPresentation = withContext(catalogUpdateComputeDispatcher) {
        val computedHomeRows = buildList {
            val displayRowsByKey = displayRows.associateBy { it.legacyKey() }
            // Build a lookup of placeholder descriptors by key for lazy catalogs
            val placeholdersByKey = synchronized(catalogStateLock) {
                placeholderDescriptors.associateBy { it.catalogKey }
            }
            val addedCollectionIds = mutableSetOf<String>()
            collectionsCache.forEach { collection ->
                val key = "collection_${collection.id}"
            if (collection.pinToTop && key !in disabledHomeCatalogKeys && addedCollectionIds.add(collection.id)) {
                add(HomeRow.CollectionRow(collection))
            }
        }
        val liveRowsSnapshot = liveRowsCache.toMap()
        val vodSnapshot = vodRowsCache
        val vodKeysSnapshot = vodRowKeys
        val emptySnapshot = emptyLiveRowKeys
        // Continue Watching, nuTube's and Upcoming where they were put (HomePlacedRows.kt); one turned off but
        // never moved is marked too, so it isn't drawn at the top.
        HOME_PLACED_ROW_KEYS.filter { it in disabledHomeCatalogKeys && it !in orderedKeys }
            .forEach { add(HomeRow.Placed(it, hidden = true)) }
        for (key in orderedKeys) {
            if (isHomePlacedRowKey(key)) { add(HomeRow.Placed(key, hidden = key in disabledHomeCatalogKeys)); continue }
            if (key in disabledHomeCatalogKeys) continue
            if (key == com.nuvio.tv.core.apps.INSTALLED_APPS_CATALOG_KEY) { // The Apps row
                installedAppsCache.takeIf { it.isNotEmpty() }?.let { add(HomeRow.InstalledApps(it)) }
                continue
            }
            val liveTitle = liveRowsSnapshot[key]
            if (liveTitle != null) {
                // On Demand: a normal catalog row of posters. A row with nothing to show is left
                // out altogether (no empty gap where it would be).
                if (key in vodKeysSnapshot) {
                    vodSnapshot[key]?.takeIf { it.items.isNotEmpty() }?.let { add(HomeRow.Catalog(it)) }
                } else if (key !in emptySnapshot) {
                    add(HomeRow.LiveRow(key, liveTitle))
                }
                continue
            }
            val collectionEntry = collectionsSnapshot[key]
            if (collectionEntry != null) {
                if (!collectionEntry.pinToTop && addedCollectionIds.add(collectionEntry.id)) {
                    add(HomeRow.CollectionRow(collectionEntry))
                }
            } else {
                    val catalogRow = displayRowsByKey[key]
                    if (catalogRow != null && catalogRow.items.isNotEmpty()) {
                        add(HomeRow.Catalog(catalogRow))
                    } else {
                        val placeholder = placeholdersByKey[key]
                        if (placeholder != null) {
                        if (currentLayout == HomeLayout.MODERN) {
                            add(HomeRow.PlaceholderCatalog(
                                catalogKey = placeholder.catalogKey,
                                stableCatalogKey = catalogRowStableKey(
                                    placeholder.addonId,
                                    placeholder.addonBaseUrl,
                                    placeholder.apiType,
                                    placeholder.catalogId
                                ),
                                addonId = placeholder.addonId,
                                addonName = placeholder.addonName,
                                addonBaseUrl = placeholder.addonBaseUrl,
                                catalogId = placeholder.catalogId,
                                catalogName = placeholder.catalogName,
                                apiType = placeholder.apiType,
                                displayTitle = placeholder.displayTitle
                            ))
                        } else {
                            val fakeItems = (0 until 8).map { i ->
                                MetaPreview(
                                    id = "__placeholder_${placeholder.catalogKey}_$i",
                                    type = com.nuvio.tv.domain.model.ContentType.fromString(placeholder.apiType),
                                    rawType = placeholder.apiType,
                                    name = " ",
                                    poster = PLACEHOLDER_IMAGE_URL,
                                    posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                                    background = null,
                                    logo = null,
                                    description = null,
                                    releaseInfo = " ",
                                    imdbRating = null,
                                    genres = emptyList()
                                )
                            }
                            add(HomeRow.Catalog(CatalogRow(
                                addonId = placeholder.addonId,
                                addonName = placeholder.addonName,
                                addonBaseUrl = placeholder.addonBaseUrl,
                                catalogId = placeholder.catalogId,
                                catalogName = placeholder.catalogName,
                                type = com.nuvio.tv.domain.model.ContentType.fromString(placeholder.apiType),
                                rawType = placeholder.apiType,
                                items = fakeItems,
                                isLoading = true,
                                hasMore = false
                            )))
                        }
                    }
                }
            }
        }
    }

    val nextGridItems = if (currentLayout == HomeLayout.GRID) {
        val posterCardWidthDp = _uiState.value.posterCardWidthDp
        val rowCount = if (posterCardWidthDp <= 104) 2 else 3
        // Provide generous upper bound of items — the Composable layer will trim
        // based on the actual column count from GridCells.Adaptive layout info.
        // We use 8 as safe max columns (widest known config) to avoid cutting too early.
        val safeMaxColumns = 8
        val maxDisplaySlots = safeMaxColumns * rowCount
        buildList {
            if (heroSectionEnabled && baseHeroItems.isNotEmpty()) {
                add(GridItem.Hero(baseHeroItems))
            }
            computedHomeRows.forEach { homeRow ->
                when (homeRow) {
                    is HomeRow.Catalog -> {
                        val row = homeRow.row
                        val isPlaceholderRow = row.isLoading &&
                            row.items.firstOrNull()?.id?.startsWith("__placeholder_") == true
                        if (row.items.isNotEmpty() && !isPlaceholderRow) {
                            add(GridItem.SectionDivider(
                                catalogName = row.catalogName,
                                catalogId = row.catalogId,
                                addonBaseUrl = row.addonBaseUrl,
                                addonId = row.addonId,
                                type = row.apiType
                            ))
                            // Show "See All" if there are more items than fit in the
                            // displayed rows, or the API indicates more pages exist.
                            val showSeeAll = row.hasMore || row.items.size > maxDisplaySlots
                            val rawMax = if (showSeeAll) maxDisplaySlots - 1 else maxDisplaySlots
                            val displayItems = row.items.take(rawMax)
                            displayItems.forEach { item ->
                                add(GridItem.Content(
                                    item = item,
                                    addonBaseUrl = row.addonBaseUrl,
                                    catalogId = row.catalogId,
                                    catalogName = row.catalogName,
                                    addonId = row.addonId
                                ))
                            }
                            if (showSeeAll) {
                                add(GridItem.SeeAll(
                                    catalogId = row.catalogId,
                                    addonId = row.addonId,
                                    addonBaseUrl = row.addonBaseUrl,
                                    type = row.apiType
                                ))
                            }
                        }
                    }
                    is HomeRow.CollectionRow -> {
                        val col = homeRow.collection
                        add(GridItem.CollectionHeader(
                            collectionId = col.id,
                            title = col.title
                        ))
                        col.folders.forEach { folder ->
                            add(GridItem.CollectionFolder(
                                collectionId = col.id,
                                collectionTitle = col.title,
                                focusGlowEnabled = col.focusGlowEnabled,
                                folder = folder
                            ))
                        }
                    }
                    is HomeRow.InstalledApps -> add(GridItem.InstalledAppsRow(homeRow.apps))
                    is HomeRow.PlaceholderCatalog -> {
                        // Grid layout: skip placeholders (grid loads all at once)
                    }
                    is HomeRow.LiveRow -> add(GridItem.LiveRow(homeRow.key, homeRow.title))
                    is HomeRow.Placed -> add(GridItem.Placed(homeRow.key, homeRow.hidden))
                }
            }
        }.let { replaceGridHeroItemsPipeline(it, baseHeroItems) }
    } else {
        currentGridItems
    }

        val projected = notflixSnapshot(
            notflixCaptured,
            orderedKeys,
            fullRowsFiltered,
            collectionsSnapshot.values.toList()
        )
        val notflixHeroSource = if (projected.heroItems.isNotEmpty() && notflixKidsFastPath) {
            projected.heroItems
        } else {
            val combined = LinkedHashMap<String, MetaPreview>()
            baseHeroItems.forEach { combined.putIfAbsent("${it.apiType.lowercase()}:${it.id.lowercase()}", it) }
            if (combined.size < 6) {
                projected.rows.asSequence()
                    .flatMap { it.catalog?.items.orEmpty().asSequence() }
                    .filter { (!it.background.isNullOrBlank() || !it.poster.isNullOrBlank()) && isNotflixRecommendable(it) }
                    .forEach { item ->
                        if (combined.size < 6) {
                            combined.putIfAbsent("${item.apiType.lowercase()}:${item.id.lowercase()}", item)
                        }
                    }
            }
            combined.values.toList()
        }
        val computedNotflixRows = projected.copy(heroItems = notflixHeroSource)

        Triple(computedHomeRows, nextGridItems, computedNotflixRows)
    }

    if (!stillCurrent()) return
    val (computedHomeRows, nextGridItems, notflixRows) = computedPresentation
    // Clear any stale error when content is now available (e.g., hero
    // catalogs loaded after the initial startup race set an error).
    val hasContent = computedHomeRows.isNotEmpty() || baseHeroItems.isNotEmpty() || displayRows.isNotEmpty()
    if (hasContent && startupGracePeriodActive) {
        startupGracePeriodActive = false
        deferredEnrichItem?.let { item ->
            deferredEnrichItem = null
            onItemFocusPipeline(item)
        }
    }

    val tmdbSettings = currentTmdbSettings
    val tmdbEnabledForCurrentLayout = tmdbSettings.enabled &&
        (_uiState.value.notflixPresentationActive || currentLayout != HomeLayout.MODERN || tmdbSettings.modernHomeEnabled)
    val shouldUseEnrichedHeroItems = tmdbEnabledForCurrentLayout &&
        (tmdbSettings.useArtwork || tmdbSettings.useBasicInfo || tmdbSettings.useDetails)
    val heroItemsToEnrich = if (_uiState.value.notflixPresentationActive && notflixRows.heroItems.isNotEmpty()) {
        notflixRows.heroItems
    } else {
        baseHeroItems
    }
    val initialHeroSignature = if (shouldUseEnrichedHeroItems && heroItemsToEnrich.isNotEmpty()) {
        heroEnrichmentSignaturePipeline(heroItemsToEnrich, tmdbSettings)
    } else null
    val initialHeroItems = if (initialHeroSignature != null && lastHeroEnrichmentSignature == initialHeroSignature && lastHeroEnrichedItems.isNotEmpty()) {
        lastHeroEnrichedItems
    } else {
        heroItemsToEnrich
    }
    val initialNotflixRows = if (_uiState.value.notflixPresentationActive && initialHeroItems.isNotEmpty()) {
        notflixRows.copy(heroItems = initialHeroItems)
    } else {
        notflixRows
    }

    val enrichmentSignature = initialHeroSignature
    val hasCachedEnrichedHero = enrichmentSignature != null &&
        lastHeroEnrichmentSignature == enrichmentSignature && lastHeroEnrichedItems.isNotEmpty()
    val resolvedHeroItems = initialHeroItems
    val resolvedGridItems = if (hasCachedEnrichedHero && currentLayout == HomeLayout.GRID) {
        replaceGridHeroItemsPipeline(nextGridItems, resolvedHeroItems)
    } else {
        nextGridItems
    }

    _uiState.update { state ->
        state.copy(
            notflixCatalog = if (generation == catalogLoadGeneration) initialNotflixRows else state.notflixCatalog,
            catalogRows = if (state.catalogRows == displayRows) state.catalogRows else displayRows,
            heroItems = if (state.heroItems == resolvedHeroItems) state.heroItems else resolvedHeroItems,
            gridItems = if (state.gridItems == resolvedGridItems) state.gridItems else resolvedGridItems,
            homeRows = if (state.homeRows == computedHomeRows) state.homeRows else computedHomeRows,
            isLoading = if (catalogsLoadInProgress && pendingCatalogLoads == 0) state.isLoading else false,
            error = if (hasContent) null else state.error
        )
    }

    if (enrichmentSignature != null) {
        heroEnrichmentJob?.cancel()
        if (!hasCachedEnrichedHero) {
            heroEnrichmentJob = viewModelScope.launch {
                val enrichedItems = enrichHeroItemsPipeline(heroItemsToEnrich, tmdbSettings)
                if (!stillCurrent()) return@launch
                lastHeroEnrichmentSignature = enrichmentSignature
                lastHeroEnrichedItems = enrichedItems
                _uiState.update { state ->
                    state.copy(
                        heroItems = if (state.heroItems == enrichedItems) state.heroItems else enrichedItems,
                        notflixCatalog = if (state.notflixCatalog.heroItems == enrichedItems) state.notflixCatalog
                            else state.notflixCatalog.copy(heroItems = enrichedItems),
                        gridItems = if (currentLayout == HomeLayout.GRID) {
                            val enrichedGrid = replaceGridHeroItemsPipeline(state.gridItems, enrichedItems)
                            if (state.gridItems == enrichedGrid) state.gridItems else enrichedGrid
                        } else state.gridItems
                    )
                }
            }
        }
    } else {
        heroEnrichmentJob?.cancel()
        lastHeroEnrichmentSignature = null
        lastHeroEnrichedItems = emptyList()
        heroItemOrder = emptyList()
    }

    schedulePosterStatusReconcilePipeline(displayRows)
}

private fun stableHeroSortKey(
    row: CatalogRow,
    item: MetaPreview,
    day: Long
): Int {
    // Notflix: the day joins the key so the billboard picks other titles each day, steady within it.
    return "${row.addonId}|${row.apiType}|${row.catalogId}|${item.id}|$day".hashCode()
}

internal fun HomeViewModel.schedulePosterStatusReconcilePipeline(rows: List<CatalogRow>) {
    posterStatusReconcileJob?.cancel()
    if (rows.isEmpty()) {
        reconcilePosterStatusObserversPipeline(rows)
        return
    }
    posterStatusReconcileJob = viewModelScope.launch {
        delay(500)
        reconcilePosterStatusObserversPipeline(rows)
    }
}

private fun extractPosterStatusItemKeys(
    rows: List<CatalogRow>
): Pair<Map<String, String>, Map<String, String>> {
    val allMovieItemsByKey = linkedMapOf<String, String>()
    val allSeriesItemsByKey = linkedMapOf<String, String>()
    for (row in rows) {
        for (item in row.items) {
            val key = homeItemStatusKey(item.id, item.apiType)
            if (!isSeriesLikeType(item.apiType)) {
                if (key !in allMovieItemsByKey) {
                    allMovieItemsByKey[key] = item.id
                }
            }
            if (item.apiType.equals("series", ignoreCase = true) || item.apiType.equals("tv", ignoreCase = true)) {
                if (key !in allSeriesItemsByKey) {
                    allSeriesItemsByKey[key] = item.id
                }
            }
        }
    }
    return allMovieItemsByKey to allSeriesItemsByKey
}

internal fun HomeViewModel.reconcilePosterStatusObserversPipeline(
    rows: List<CatalogRow>,
    precomputedKeys: Pair<Map<String, String>, Map<String, String>>? = null
) {
    // Movies and every other one-video type (an add-on's "youtube", say) are watched as a whole.
    val (allMovieItemsByKey, allSeriesItemsByKey) = precomputedKeys ?: extractPosterStatusItemKeys(rows)
    val desiredMovieKeys = allMovieItemsByKey.keys

    if (desiredMovieKeys != lastMovieWatchedItemKeys) {
        lastMovieWatchedItemKeys = desiredMovieKeys
        movieWatchedObserverJobs.values.forEach { it.cancel() }
        movieWatchedObserverJobs.clear()
        movieWatchedBatchJob?.cancel()

        if (desiredMovieKeys.isNotEmpty()) {
            movieWatchedBatchJob = viewModelScope.launch {
                watchProgressRepository.observeWatchedMovieIds()
                    .collectLatest { watchedIds ->
                        val movieStatus = buildMap(allMovieItemsByKey.size) {
                            allMovieItemsByKey.forEach { (statusKey, contentId) ->
                                put(statusKey, contentId in watchedIds)
                            }
                        }
                        _uiState.update { state ->
                            // Merge with existing status to preserve series entries.
                            val merged = state.movieWatchedStatus
                                .filterKeys { it !in desiredMovieKeys } + movieStatus
                            if (state.movieWatchedStatus == merged) {
                                state
                            } else {
                                state.copy(movieWatchedStatus = merged)
                            }
                        }
                    }
            }
        }
    }

    // Update series watched status from CW pipeline's fully-watched resolution.
    // This piggybacks on the meta lookups CW already performs — no extra network calls.
    val desiredSeriesKeys = allSeriesItemsByKey.keys
    if (desiredSeriesKeys != lastSeriesWatchedItemKeys) {
        lastSeriesWatchedItemKeys = desiredSeriesKeys
        seriesWatchedObserverJob?.cancel()
        if (desiredSeriesKeys.isNotEmpty()) {
            // A profile switch cancels this job and starts the new profile's, so its badge writes name this profile.
            val observerProfileId = profileManager.activeProfileId.value
            seriesWatchedObserverJob = viewModelScope.launch {
                combine(
                    fullyWatchedSeriesIds.fullyWatchedSeriesIds,
                    watchProgressRepository.watchedItems
                ) { fullyWatched, watchedItems ->
                    fullyWatched to watchedItems
                }.collectLatest { (fullyWatched, watchedItems) ->
                    val seriesStatus = withContext(Dispatchers.Default) {
                        val effectiveFullyWatched = if (
                            watchProgressRepository.activeProviderOwnsCompletedHistoryProjection()
                        ) {
                            fullyWatched
                        } else {
                            reconcileFullyWatchedFromLocalItems(
                                fullyWatched = fullyWatched,
                                watchedItems = watchedItems,
                                seriesContentIds = allSeriesItemsByKey.values,
                                profileId = observerProfileId
                            )
                        }
                        buildMap(allSeriesItemsByKey.size) {
                            allSeriesItemsByKey.forEach { (statusKey, contentId) ->
                                put(statusKey, contentId in effectiveFullyWatched)
                            }
                        }
                    }
                    _uiState.update { state ->
                        val merged = state.movieWatchedStatus
                            .filterKeys { it !in desiredSeriesKeys } + seriesStatus
                        if (state.movieWatchedStatus == merged) state
                        else state.copy(movieWatchedStatus = merged)
                    }
                }
            }
        } else {
            seriesWatchedObserverJob = null
        }
    }

    _uiState.update { state ->
        val trimmedMovieWatchedPending =
            state.movieWatchedPending.filterTo(linkedSetOf()) { it in desiredMovieKeys }

        if (trimmedMovieWatchedPending == state.movieWatchedPending) {
            state
        } else {
            state.copy(movieWatchedPending = trimmedMovieWatchedPending)
        }
    }
}

internal fun HomeViewModel.reconcileFullyWatchedFromLocalItems(
    fullyWatched: Set<String>,
    watchedItems: List<WatchedItem>,
    seriesContentIds: Iterable<String>,
    profileId: Int
): Set<String> {
    val watchedEpisodesByContentId = watchedItems
        .filter { it.season != null && it.episode != null }
        .groupBy { it.contentId }
        .mapValues { (_, items) -> items.map { it.season!! to it.episode!! }.toSet() }
    val cacheResolvedIds = mutableSetOf<String>()
    val cacheResolvedFullyWatched = buildSet {
        seriesContentIds.forEach { contentId ->
            val requiredEpisodes = synchronized(cwBadgeEpisodeCache) {
                cwBadgeEpisodeCache["series:$contentId"] ?: cwBadgeEpisodeCache["tv:$contentId"]
            } ?: return@forEach
            cacheResolvedIds.add(contentId)
            val watchedEpisodes = watchedEpisodesByContentId[contentId].orEmpty()
            if (requiredEpisodes.isNotEmpty() && requiredEpisodes.all { it in watchedEpisodes }) {
                add(contentId)
            }
        }
    }
    if (cacheResolvedIds.isEmpty()) return fullyWatched
    return fullyWatchedSeriesIds.updateIdsWithValidation(cacheResolvedIds, profileId = profileId) { ids ->
        (ids - cacheResolvedIds) + cacheResolvedFullyWatched
    } ?: emptySet()
}

/**
 * Re-request page 1 of every catalog that is already on screen and swap each result in
 * place.  Unlike [loadAllCatalogsPipeline] with `forceReload`, this leaves the row list,
 * its order and the loading placeholders untouched, so the vertical layout never reflows
 * and focus stays on the card the user left it on.
 */
