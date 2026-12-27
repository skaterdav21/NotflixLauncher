package com.nuvio.tv.ui.screens.collection

import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.data.trailer.matchesNotflixTrailerLanguage

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.profile.ActiveProfileAgeGate
import com.nuvio.tv.core.tmdb.TmdbCollectionSourceResolver
import com.nuvio.tv.core.util.hasNoReleaseInfo
import com.nuvio.tv.core.util.isUnreleased
import com.nuvio.tv.core.trakt.TraktPublicListSourceResolver
import com.nuvio.tv.data.trailer.TrailerService
import com.nuvio.tv.data.local.CollectionsDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.domain.model.collectionCatalogRequest
import com.nuvio.tv.domain.model.collectionExtraArgs
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.CollectionSource
import com.nuvio.tv.domain.model.CollectionFolder
import com.nuvio.tv.domain.model.FocusedPosterTrailerPlaybackTarget
import com.nuvio.tv.domain.model.FolderViewMode
import com.nuvio.tv.domain.model.HomeImdbRatingsVisibility
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.RatingSource
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import com.nuvio.tv.ui.screens.home.HomeUiState
import com.nuvio.tv.ui.screens.home.ModernCarouselRowBuildCache
import com.nuvio.tv.domain.repository.CatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import javax.inject.Inject

data class FolderDetailUiState(
    val folder: CollectionFolder? = null,
    val collectionTitle: String = "",
    val viewMode: FolderViewMode = FolderViewMode.TABBED_GRID,
    val homeLayout: HomeLayout = HomeLayout.MODERN,
    val homeImdbRatingsVisibility: HomeImdbRatingsVisibility = HomeImdbRatingsVisibility.SHOW_ALL,
    val posterLabelsEnabled: Boolean = true,
    val modernPosterLabelsEnabled: Boolean = false,
    val catalogAddonNameEnabled: Boolean = true,
    val catalogTypeSuffixEnabled: Boolean = true,
    val hideUnreleasedContent: Boolean = false,
    val showFullReleaseDate: Boolean = true,
    val modernLandscapePostersEnabled: Boolean = false,
    val modernHeroFullScreenBackdropEnabled: Boolean = false,
    val alwaysShowLandscapeClearlogo: Boolean = false,
    val heroDescriptionAutoScrollEnabled: Boolean = false,
    val focusedPosterBackdropExpandEnabled: Boolean = false,
    val focusedPosterBackdropExpandDelaySeconds: Int = 3,
    val focusedPosterBackdropTrailerEnabled: Boolean = false,
    val focusedPosterBackdropTrailerMuted: Boolean = true,
    val focusedPosterBackdropTrailerPlaybackTarget: FocusedPosterTrailerPlaybackTarget =
        FocusedPosterTrailerPlaybackTarget.HERO_MEDIA,
    val classicFocusGradientEnabled: Boolean = false,
    val posterCardWidthDp: Int = 126,
    val posterCardHeightDp: Int = 189,
    val posterCardCornerRadiusDp: Int = 12,
    val tabs: List<FolderTab> = emptyList(),
    val selectedTabIndex: Int = 0,
    val isLoading: Boolean = true,
    val followLayoutHomeState: HomeUiState? = null,
    val movieWatchedStatus: Map<String, Boolean> = emptyMap(),
    /** M67: títulos ocultos del perfil activo; la rejilla los quita, como Inicio. */
    val hiddenTitleKeys: Set<String> = emptySet(),
    val hiddenTitleUndo: com.nuvio.tv.ui.screens.home.HiddenTitleUndo? = null
)

data class FolderTab(
    val label: String,
    val typeLabel: String = "",
    val rawType: String = "",
    val source: CollectionSource? = null,
    val catalogRow: CatalogRow? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val isAllTab: Boolean = false
)

data class FolderDetailGridFocusState(
    val verticalScrollIndex: Int = 0,
    val verticalScrollOffset: Int = 0,
    val focusedItemKey: String? = null,
    val hasSavedFocus: Boolean = false
)

internal const val TRAILER_PREVIEW_DEBOUNCE_MS = 180L

/** Pages in a row that may come back empty after filtering before paging stops (2 GB TV: bounded requests). */
internal const val EMPTY_PAGE_SKIPS = 3

@HiltViewModel
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FolderDetailViewModel @Inject constructor(
    @ApplicationContext internal val appContext: Context,
    savedStateHandle: SavedStateHandle,
    internal val collectionsDataStore: CollectionsDataStore,
    internal val addonRepository: AddonRepository,
    internal val catalogRepository: CatalogRepository,
    internal val layoutPreferenceDataStore: LayoutPreferenceDataStore,
    internal val watchProgressRepository: WatchProgressRepository,
    internal val watchedSeriesStateHolder: com.nuvio.tv.data.local.WatchedSeriesStateHolder,
    internal val tmdbService: com.nuvio.tv.core.tmdb.TmdbService,
    internal val tmdbMetadataService: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    internal val tmdbSettingsDataStore: com.nuvio.tv.data.local.TmdbSettingsDataStore,
    internal val mdbListRepository: com.nuvio.tv.data.repository.MDBListRepository,
    private val mdbListSettingsDataStore: com.nuvio.tv.data.local.MDBListSettingsDataStore,
    internal val metaRepository: com.nuvio.tv.domain.repository.MetaRepository,
    internal val trailerService: TrailerService,
    internal val tmdbCollectionSourceResolver: TmdbCollectionSourceResolver,
    internal val traktPublicListSourceResolver: TraktPublicListSourceResolver,
    internal val trailerPlayerPool: com.nuvio.tv.core.player.TrailerPlayerPool,
    internal val backgroundTrailerController: com.nuvio.tv.core.player.BackgroundTrailerController,
    internal val ageGate: ActiveProfileAgeGate,
    playerSettingsDataStore: com.nuvio.tv.data.local.PlayerSettingsDataStore,
    private val hiddenTitlesRepository: com.nuvio.tv.domain.repository.HiddenTitlesRepository,
    private val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    // M68: the KIDS folder follows the same TMDB variant as the Home rows when a key is available.
    internal val integrationConfig: com.nuvio.tv.data.local.NotflixIntegrationConfig =
        com.nuvio.tv.data.local.NotflixIntegrationConfig { com.nuvio.tv.data.local.NotflixIntegrationCredentials() },
    val posterOptions: com.nuvio.tv.ui.components.posteroptions.PosterOptionsController,
    internal val builtInCatalogs: com.nuvio.tv.core.catalog.BuiltInCatalogs = com.nuvio.tv.core.catalog.BuiltInCatalogs.None,
    private val discoverFolders: com.nuvio.tv.core.discover.DiscoverFolderSupport? = null
) : ViewModel() {

    /** M63: el botón Reproducir de la tarjeta respeta el mismo ajuste de autoarranque que Inicio. */
    val effectiveAutoplayEnabled = playerSettingsDataStore.playerSettings
        .map(com.nuvio.tv.core.player.StreamAutoPlayPolicy::isEffectivelyEnabled)
        .distinctUntilChanged()

    internal val collectionId: String = savedStateHandle["collectionId"] ?: ""
    internal val folderId: String = savedStateHandle["folderId"] ?: ""

    internal val _uiState = MutableStateFlow(FolderDetailUiState())
    val uiState: StateFlow<FolderDetailUiState> = _uiState.asStateFlow()
    val activeProfileId = profileManager.activeProfileId

    internal var movieWatchedJob: Job? = null
    internal var enrichFocusJob: Job? = null
    internal val enrichedItemIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    internal val backgroundMetaPrefetchedIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    internal val _enrichingItemId = MutableStateFlow<String?>(null)
    val enrichingItemId: StateFlow<String?> = _enrichingItemId.asStateFlow()
    internal val _enrichedPreviews = MutableStateFlow<Map<String, MetaPreview>>(emptyMap())
    val enrichedPreviews: StateFlow<Map<String, MetaPreview>> = _enrichedPreviews.asStateFlow()
    internal val _trailerPreviewUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val trailerPreviewUrls: StateFlow<Map<String, String>> = _trailerPreviewUrls.asStateFlow()
    internal val _trailerPreviewAudioUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val trailerPreviewAudioUrls: StateFlow<Map<String, String>> = _trailerPreviewAudioUrls.asStateFlow()
    internal val trailerPreviewLoadingIds = mutableSetOf<String>()
    internal val trailerPreviewNegativeCache = mutableSetOf<String>()
    internal var trailerPreviewAppLanguage: String? = null
    internal val trailerPreviewYoutubeKeys = mutableMapOf<String, String>()
    internal var continueTrailerInDetails = false
    internal val modernCarouselRowBuildCache = ModernCarouselRowBuildCache()
    internal var activeTrailerPreviewItemId: String? = null
    internal var trailerPreviewRequestVersion: Long = 0L
    internal var trailerPreviewJob: Job? = null

    // M63: lectura mínima del pedido oficial para el resolvedor de tráiler compartido.
    internal val trailerPreviewVersion: Long get() = trailerPreviewRequestVersion
    internal val trailerPreviewJobRef: Job? get() = trailerPreviewJob
    internal fun trailerPreviewLoading(itemId: String): Boolean = itemId in trailerPreviewLoadingIds
    internal fun trailerPreviewNegative(itemId: String): Boolean = itemId in trailerPreviewNegativeCache
    internal fun trailerPreviewVideoUrl(itemId: String): String? = _trailerPreviewUrls.value[itemId]
    internal fun trailerPreviewAudioUrl(itemId: String): String? = _trailerPreviewAudioUrls.value[itemId]
    internal fun cancelTrailerPreview(itemId: String, version: Long, job: Job?) {
        if (trailerPreviewRequestVersion != version) return
        if (job != null && trailerPreviewJob !== job) return
        trailerPreviewRequestVersion++
        trailerPreviewLoadingIds.remove(itemId)
        if (activeTrailerPreviewItemId == itemId) activeTrailerPreviewItemId = null
        job?.cancel()
    }

    /** Items for which enrichment was attempted but produced no enriched data. */
    internal val _failedEnrichmentIds = MutableStateFlow<Set<String>>(emptySet())
    val failedEnrichmentIds: StateFlow<Set<String>> = _failedEnrichmentIds.asStateFlow()

    internal val _scrollToTopTrigger = MutableStateFlow(0)
    val scrollToTopTrigger: StateFlow<Int> = _scrollToTopTrigger.asStateFlow()

    internal var adjacentItemPrefetchJob: Job? = null
    internal var pendingAdjacentPrefetchItemId: String? = null
    internal val prefetchedTmdbIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    internal val prefetchedExternalMetaIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    // MDBList batch prefetch for folder detail (follow-layout modern hero)
    internal val mdbBatchNegativeIds: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    internal var mdbBatchJob: Job? = null
    @Volatile internal var mdbBatchHasFired = false
    @Volatile internal var mdbLastFocusedRowKey: String? = null
    @Volatile internal var currentMdbListSettings: com.nuvio.tv.domain.model.MDBListSettings? = null

    internal val _rowsFocusState = MutableStateFlow(com.nuvio.tv.ui.screens.home.HomeScreenFocusState())
    val rowsFocusState: StateFlow<com.nuvio.tv.ui.screens.home.HomeScreenFocusState> = _rowsFocusState.asStateFlow()

    internal val _followLayoutFocusState = MutableStateFlow(com.nuvio.tv.ui.screens.home.HomeScreenFocusState())
    val followLayoutFocusState: StateFlow<com.nuvio.tv.ui.screens.home.HomeScreenFocusState> = _followLayoutFocusState.asStateFlow()

    internal val _tabFocusStates = MutableStateFlow<Map<Int, FolderDetailGridFocusState>>(emptyMap())
    val tabFocusStates: StateFlow<Map<Int, FolderDetailGridFocusState>> = _tabFocusStates.asStateFlow()

    private val hiddenUndoTimeout = com.nuvio.tv.ui.screens.home.HiddenTitleUndoTimeout(viewModelScope) { undo ->
        _uiState.update { if (it.hiddenTitleUndo == undo) it.copy(hiddenTitleUndo = null) else it }
    }
    fun setHiddenUndoFocused(undo: com.nuvio.tv.ui.screens.home.HiddenTitleUndo, focused: Boolean) =
        hiddenUndoTimeout.focus(undo, focused)
    private var hiddenWriteJob: Job? = null
    internal var derivedKidsFolder = false

    init {
        posterOptions.bind(viewModelScope)
        loadFolder()
        observeWatchedStatusCombined()
        // M67: títulos ocultos del perfil activo; solo en el dispositivo, como en Inicio.
        viewModelScope.launch {
            profileManager.activeProfileId
                .flatMapLatest { hiddenTitlesRepository.observe(it) }
                .collect { keys ->
                    _uiState.update { state ->
                        val undo = state.hiddenTitleUndo?.takeIf { it.profileId == profileManager.activeProfileId.value }
                        if (state.hiddenTitleKeys == keys && state.hiddenTitleUndo == undo) state
                        else state.copy(hiddenTitleKeys = keys, hiddenTitleUndo = undo)
                    }
                }
        }
        viewModelScope.launch {
            mdbListSettingsDataStore.settings.distinctUntilChanged().collect { currentMdbListSettings = it }
        }
        viewModelScope.launch {
            layoutPreferenceDataStore.focusedPosterTrailerContinueInDetails.collect { enabled ->
                continueTrailerInDetails = enabled
            }
        }
    }

    /**
     * M67: estado y acciones de Mi lista y Visto de la tarjeta abierta. Se delega en el controlador
     * del menú largo de esta pantalla: es quien ya escribe en la biblioteca y en el progreso.
     */
    fun refreshCardStatus(item: MetaPreview) = posterOptions.refreshCardStatus(item)

    fun toggleCardLibrary(item: MetaPreview, addonBaseUrl: String?) =
        posterOptions.toggleLibraryFor(item, addonBaseUrl)

    fun toggleCardWatched(item: MetaPreview) = posterOptions.toggleWatchedFor(item)

    /** M67: Oculta el título en el perfil activo con el mismo almacén que usa Inicio. */
    fun hideTitle(item: MetaPreview) {
        val profileId = profileManager.activeProfileId.value
        val key = com.nuvio.tv.data.local.hiddenTitleKey(item.apiType, item.id)
        hiddenWriteJob = viewModelScope.launch { hiddenTitlesRepository.hide(profileId, key, item.name, item.poster) }
        val undo = com.nuvio.tv.ui.screens.home.HiddenTitleUndo(profileId, key, item.name)
        _uiState.update { it.copy(hiddenTitleUndo = undo) }
        hiddenUndoTimeout.start(undo)
    }

    fun undoHideTitle() {
        val undo = _uiState.value.hiddenTitleUndo ?: return
        val write = hiddenWriteJob
        hiddenUndoTimeout.cancel()
        if (undo.profileId != profileManager.activeProfileId.value) {
            _uiState.update { it.copy(hiddenTitleUndo = null) }; return
        }
        _uiState.update { it.copy(hiddenTitleUndo = null) }
        viewModelScope.launch {
            write?.join()
            hiddenTitlesRepository.show(undo.profileId, undo.key)
        }
    }

    /** The Discover tile this page shows, if it is one. */
    private val discoverSliceId: String? get() = discoverFolders?.sliceId(collectionId, folderId)
    val discoverSliceSaved: kotlinx.coroutines.flow.Flow<Boolean>?
        get() = discoverSliceId?.let { id -> discoverFolders?.isSaved(id) }

    fun toggleDiscoverSlice() {
        val id = discoverSliceId ?: return
        viewModelScope.launch { discoverFolders?.toggleSaved(id) }
    }

    internal suspend fun discoverVisible(items: List<MetaPreview>): List<MetaPreview> =
        if (discoverSliceId != null) discoverFolders?.withoutSeen(items) ?: items else items

    internal val hasAllTab: Boolean
        get() {
            val state = _uiState.value
            val folder = state.folder ?: return false
            return state.tabs.firstOrNull()?.isAllTab == true && folder.sources.size >= 2
        }

    internal suspend fun filterFolderItems(items: List<MetaPreview>): List<MetaPreview> =
        if (derivedKidsFolder) ageGate.filterForLimit(items, com.nuvio.tv.core.profile.AgeLevel.TP)
        else ageGate.filter(items)

    internal suspend fun filterFolderRow(row: CatalogRow): CatalogRow =
        if (derivedKidsFolder) row.copy(items = filterFolderItems(row.items)) else ageGate.filterRow(row)

    internal suspend fun publishAgeFilteredPage(row: CatalogRow, publish: (CatalogRow, Boolean) -> Unit) {
        if (derivedKidsFolder) {
            ageGate.filterKidsProgressively(row.items, com.nuvio.tv.core.profile.AgeLevel.TP) { items, complete ->
                publish(row.copy(items = items), complete)
            }
        } else {
            publish(filterFolderRow(row), true)
        }
    }

    internal fun String.toCollectionRawType(): String {
        return if (lowercase() == "tv") "series" else this
    }
}

/**
 * Drops unreleased items from a freshly-loaded row when the user toggle is on.
 * [treatMissingDateAsUnreleased] additionally drops items that have no release
 * information at all — used for TMDB- and Trakt-resolved rows, where a missing
 * release date means the title is unannounced (#2793). Addon rows keep the
 * lenient behavior because sparse addon metadata often omits dates for
 * released content.
 */
internal fun CatalogRow.filteredForRelease(
    hideUnreleased: Boolean,
    treatMissingDateAsUnreleased: Boolean = false
): CatalogRow {
    if (!hideUnreleased) return this
    val today = java.time.LocalDate.now()
    val filtered = items.filterNot { item ->
        item.isUnreleased(today) || (treatMissingDateAsUnreleased && item.hasNoReleaseInfo())
    }
    return if (filtered.size == items.size) this else copy(items = filtered)
}
