package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.livetv.data.LiveTvPosterResolver
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.parental.ParentalControls
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import com.nuvio.tv.livetv.data.setVodSorts
import com.nuvio.tv.livetv.data.setVodTidyHidden
import com.nuvio.tv.ui.util.localizedGenreLabel

/** The left-hand list: "All", "Recently added", then the providers' categories. */
sealed interface OnDemandSection {
    val key: String
    data object All : OnDemandSection { override val key = "__all__" }
    data object Recent : OnDemandSection { override val key = "__recent__" }
    data class Category(val category: VodCategory, val playlistName: String?) : OnDemandSection {
        override val key: String get() = category.uid
    }
    /** Browsing by genre (from the provider's genre tags). */
    data class Genre(val name: String, val count: Int) : OnDemandSection {
        override val key: String get() = "genre:$name"
    }
}

data class OnDemandUiState(
    val kind: VodKind = VodKind.MOVIE,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val sections: List<OnDemandSection> = listOf(OnDemandSection.All, OnDemandSection.Recent),
    val selectedKey: String = OnDemandSection.All.key,
    val items: List<VodItem> = emptyList(),
    val loading: Boolean = true,
    val endReached: Boolean = false,
    val query: String = "",
    val sort: VodSort = VodSort.DEFAULT,
    /** Left list shows genres instead of the provider's categories. */
    val byGenre: Boolean = false,
    /** Whether this kind has genre information at all (shows the Genres switch). */
    val hasGenres: Boolean = false
)

/** Where selecting a title leads. */
sealed interface OnDemandTarget {
    /** Found in one of your addon catalogs: open it on Nuvio's details page. */
    data class Details(val itemId: String, val itemType: String, val addonBaseUrl: String?, val uid: String) : OnDemandTarget
    /** Not in your catalogs: show the provider's own details. */
    data class Provider(val item: VodItem) : OnDemandTarget
}

@HiltViewModel
class OnDemandViewModel @Inject constructor(
    internal val repository: OnDemandRepository,
    internal val prefs: LiveTvPreferences,
    internal val resolver: LiveTvPosterResolver,
    internal val tmdb: com.nuvio.tv.core.tmdb.TmdbService,
    private val tmdbMetadata: com.nuvio.tv.core.tmdb.TmdbMetadataService,
    internal val metaRepository: com.nuvio.tv.domain.repository.MetaRepository,
    internal val trailerService: com.nuvio.tv.data.trailer.TrailerService,
    internal val watchProgressRepository: com.nuvio.tv.domain.repository.WatchProgressRepository,
    private val watchedSeriesStateHolder: com.nuvio.tv.data.local.WatchedSeriesStateHolder,
    @dagger.hilt.android.qualifiers.ApplicationContext internal val appContext: android.content.Context,
    private val layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    internal val matchFixes: com.nuvio.tv.livetv.data.TitleMatchFixes,
    internal val tidy: TidyViewSource
) : ViewModel() {

    /** Your poster provider's pattern for Home rows (Settings › Layout), or "" when none. */
    @Volatile internal var posterPattern: String = ""

    internal val imdbIds = com.nuvio.tv.livetv.data.boundedCache<String, String>(2_000)

    internal val names = com.nuvio.tv.livetv.data.boundedCache<String, String>(3_000)

    internal val _ui = MutableStateFlow(OnDemandUiState(sort = lastSort))
    val ui: StateFlow<OnDemandUiState> = _ui.asStateFlow()

    val settings: StateFlow<LiveTvSettings> =
        prefs.settings.stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    val user: StateFlow<LiveUserState> =
        prefs.userState.stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())
    val status = repository.status
    internal val playlistNames: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** The playlist of the title last highlighted on the On Demand page. */
    private val focusedPlaylist = MutableStateFlow<String?>(null)

    /** The grid layout's header: "On Demand - <playlist>", for the title you're on. */
    val homeHeader: StateFlow<String> = kotlinx.coroutines.flow.combine(focusedPlaylist, playlistNames) { id, names ->
        id?.let { names[it] }?.takeIf { it.isNotBlank() }?.let { str(R.string.iptv_cx_on_demand_playlist, it) } ?: str(R.string.home_rows_section_vod)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, str(R.string.home_rows_section_vod))

    internal var groupLabels: Pair<VodGroupNames, Map<String, String>>? = null

    internal var loadJob: Job? = null
    /** Hidden and locked categories as of the last reload (the settings flow can lag behind). */
    @Volatile internal var excludedNow: Set<String> = emptySet()
    internal val posters = com.nuvio.tv.livetv.data.boundedCache<String, String>(3_000)

    init {
        repository.start()
        viewModelScope.launch {
            com.nuvio.tv.livetv.data.PlaybackMemory.compact.collect { compact ->
                if (compact) {
                    homeWarmJob?.cancel()
                    homeWarmAnchor = null
                    // Full provider fields reload by UID and revision in resolveHomeItem.
                    // The cache itself protects the focused item.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        homeFullItems.retain(emptySet())
                    }
                }
            }
        }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { VodPictures.tidy(appContext) }
        // A poster provider set in Nuvio (RPDB and the like) shows on On Demand cards too.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(layoutPrefs.customPosterUrlPattern, layoutPrefs.customPosterEnabledScreens) { pattern, screens ->
                com.nuvio.tv.core.poster.patternForScreen(pattern, com.nuvio.tv.core.poster.CustomPosterScreen.HOME, screens)
            }.distinctUntilChanged().collect { p ->
                if (p == posterPattern) return@collect
                posterPattern = p
                updateHomeRows()
            }
        }
        viewModelScope.launch { repository.version.collect { reload() } }
        // New genres from the background fill: refresh the lists, keep your place.
        viewModelScope.launch { repository.genreUpdates.drop(1).collect { refreshGenres() } }
        // Tidy View: a fresher trending list or new directors came in: redraw the page.
        // While the page is still being worked out, the redraw waits for it to finish (starting
        // over each time something came in kept big catalogs loading for minutes).
        viewModelScope.launch {
            tidy.updates.drop(1).collect {
                if (homeActive && _home.value.tidy) {
                    if (homeLoadJob?.isActive == true) tidyRedrawPending = true else loadHome()
                }
            }
        }
        // Only reload when hidden or locked categories actually change (not on every saved setting).
        viewModelScope.launch {
            prefs.userState.map { listOf(it.vodHiddenCategories, it.lockedGroups, it.hiddenPlaylists, it.vodPlaylist) }
                .distinctUntilChanged()
                .drop(1)
                .collect { reload(keepSelection = true) }
        }
        viewModelScope.launch { ParentalControls.unlocked.drop(1).collect { reload(keepSelection = true); if (homeActive) loadHome() } }
        viewModelScope.launch { ParentalControls.adultUnlocked.drop(1).collect { reload(keepSelection = true); if (homeActive) loadHome() } }
        // Changed in the page's own settings panel, with the page still up.
        viewModelScope.launch {
            prefs.settings.map { it.vodDefaultSort to it.vodMergeDuplicates }.distinctUntilChanged().drop(1).collect { if (homeActive) loadHome() }
        }
        // Names change without rereading catalog pages or restarting metadata enrichment.
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                prefs.settings.map { VodGroupNames.from(it) }.distinctUntilChanged(),
                prefs.userState.map { it.vodGroupNames }.distinctUntilChanged()
            ) { policy, renamed -> policy to renamed }
                .onEach { groupLabels = it }
                .drop(1)
                .collect { (policy, renamed) ->
                    // Invalidate an older asynchronous card build, then change only labels.
                    homePublishVersion.incrementAndGet()
                    homeGroups = homeGroups.map { (c, n) -> c to if (TidyIds.isTidy(c)) n else policy.display(c.name, renamed[c.uid]) }
                    _home.value = withGroupLabels(_home.value)
                }
        }
    }

    /** Adult titles (by their own name or their category's): played without saving their place. */
    suspend fun isAdult(item: VodItem): Boolean = runCatching { repository.isAdult(item) }.getOrDefault(false)

    suspend fun movieUrl(item: VodItem): String? = repository.movieUrl(item)

    // ------------------------------------------------------------------ loading

    internal val _home = MutableStateFlow(VodHomeState())
    /** Rows (your provider's groups) for the On Demand page in Nuvio's home layouts. */
    val home: StateFlow<VodHomeState> = _home

    internal val homeItems = java.util.concurrent.ConcurrentHashMap<String, List<VodItem>>()
    internal val homeEnded = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    internal val homeCacheLock = Any()
    internal val homeMatched: VodHomeCache<com.nuvio.tv.domain.model.MetaPreview> = VodHomeCache(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = ::homeMetaChars, pinned = { homeFocusedUid }, removed = { uid ->
            homeHits.remove(uid); homeDetailed.remove(uid); homeTried.remove(uid); markHomeChanged(uid)
        }, lock = homeCacheLock)
    internal val homeTried = VodHomeSet(HOME_DETAIL_ITEMS)
    internal val homeFullItems = VodHomeCache<VodItem>(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = { it.name.length.toLong() + it.id.length + it.icon.orEmpty().length + it.providerPlot.orEmpty().length +
            it.stalkerRef?.command.orEmpty().length + it.stalkerSeriesVariant.orEmpty().length }, pinned = { homeFocusedUid }, lock = homeCacheLock)
    internal var homeFullItemRevision: Int? = null
    internal val homeItemRows = VodHomeCache<String>(HOME_DETAIL_ITEMS, Long.MAX_VALUE)
    @Volatile internal var homeGroups: List<Pair<VodCategory, String>> = emptyList()
    internal var homeEnrichJob: kotlinx.coroutines.Job? = null
    private var homeLoadJob: Job? = null
    @Volatile internal var homeGeneration = 0
    private val homeMoreJobs = HashMap<String, Job>()
    internal val homeInitialJobs = HashMap<String, Job>()
    internal val homeRefreshNeeded = HashSet<String>()
    internal val homeReadFailures = HashMap<String, Int>()
    internal val homeReadGate = kotlinx.coroutines.sync.Semaphore(2)
    @Volatile internal var homeFocusRow: String? = null
    @Volatile internal var homeActive = false
    internal val homeRowVersions = ConcurrentHashMap<String, Long>()
    internal val homeMetadataClock = java.util.concurrent.atomic.AtomicLong()
    internal data class CachedHomeRow(
        val items: List<VodItem>, val metadataVersion: Long, val name: String,
        val pattern: String, val hasMore: Boolean, val row: com.nuvio.tv.domain.model.CatalogRow
    )
    internal val homeRowCache = ConcurrentHashMap<String, CachedHomeRow>()
    private data class HomeRowReadSpec(val revision: Int, val category: VodCategory, val sort: Pair<VodSort, Long>, val merge: Boolean, val english: Boolean, val extra: String = "")
    private val homeReadSpecs = HashMap<String, HomeRowReadSpec>()
    internal var homeFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    internal var homeGridFocusState = com.nuvio.tv.ui.screens.home.HomeScreenFocusState()
    internal val _homeFocusEpoch = MutableStateFlow(0)
    internal val homeFocusEpoch: StateFlow<Int> = _homeFocusEpoch.asStateFlow()
    internal var homeFocusResetRow: String? = null
    internal val discardedHomeShells = ConcurrentHashMap.newKeySet<String>()

    internal var homeWarmJob: Job? = null
    internal var homeWarmAnchor: String? = null
    /** Full provider fields are fetched only when a title is opened, never from a UI getter. */
    suspend fun resolveHomeItem(metaId: String): VodItem? {
        val uid = VodHomeIds.uidOf(metaId) ?: return null
        repeat(2) {
            val generation = homeGeneration
            val rowsGeneration = homeRowsGeneration
            val revision = ensureFullItemRevision()
            val anchor = homeItemByUid(uid) ?: return null
            val cached = homeFullItems[uid]
            val full = cached ?: repository.itemByUid(uid) ?: return null
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (generation == homeGeneration && rowsGeneration == homeRowsGeneration && revision == repository.version.value) {
                if (cached == null) homeFullItems[uid] = full
                // SQLite's current command/source identity wins. Only the row's display
                // context differs for the same provider id in two catalog rows.
                return if (full.categoryId == anchor.categoryId && full.copies == anchor.copies) full
                    else full.copy(categoryId = anchor.categoryId, copies = anchor.copies)
            }
        }
        return null
    }

    internal data class HomeReadStamp(val catalog: Int, val page: Int, val rows: Int)
    suspend fun homeTarget(metaId: String): OnDemandTarget? = homeSnapshot(metaId) { targetFor(it) }
    data class HomeOptions(val item: VodItem, val details: Pair<com.nuvio.tv.domain.model.MetaPreview, String?>?)
    /** Builds the page: every group in your order, hidden and locked ones left out. */
    fun loadHome() {
        homeLoadJob?.cancel()
        homeInitialJobs.values.toList().forEach { it.cancel() }
        homeInitialJobs.clear()
        homeMoreJobs.values.toList().forEach { it.cancel() }
        homeMoreJobs.clear()
        homeEnrichJob?.cancel()
        homeWarmJob?.cancel()
        homeWarmAnchor = null
        retryJob?.cancel()
        val generation = ++homeGeneration
        homeActive = true
        tidyRedrawPending = false
        homeLoadJob = viewModelScope.launch {
          try {
            val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
            val labelsBeforeRead = groupLabels
            val user = prefs.userState.first()
            val s = prefs.settings.first()
            val orderIndex = user.vodGroupOrder.withIndex().associate { (i, uid) -> uid to i }
            val ordered = cats.withIndex()
                .sortedWith(compareBy({ orderIndex[it.value.uid] ?: Int.MAX_VALUE }, { it.index }))
                .map { it.value }
            val groupNames = VodGroupNames.from(s)
            // Groups of a playlist this profile doesn't show aren't listed at all.
            val entries = ordered.filter { it.playlistId !in user.hiddenPlaylists }.map { c ->
                VodGroupEntry(
                    uid = c.uid,
                    defaultName = c.name,
                    name = user.vodGroupNames[c.uid]?.takeIf { it.isNotBlank() } ?: c.name,
                    visible = c.uid !in user.vodHiddenCategories,
                    kind = c.kind,
                    sort = user.vodSorts[c.uid],
                    cleanedDefaultName = groupNames.display(c.name),
                    manuallyNamed = !user.vodGroupNames[c.uid].isNullOrBlank()
                )
            }
            // The playlist picked at the top of the page (every playlist when none is).
            val picked = pickedPlaylistOf(user, cats)
            publishPlaylistChoices(user, cats, picked)
            val visible = ordered.filter { c ->
                !user.hidesVodCategory(c.uid) && (picked == null || c.playlistId == picked) &&
                    !ParentalControls.isLocked("vod:${c.uid}", c.name, settings.value, user.lockedGroups)
            }
            val tidyOn = user.vodTidy
            var collections: List<com.nuvio.tv.domain.model.Collection> = emptyList()
            var tidyExtra: Map<String, String> = emptyMap()
            if (tidyOn) {
                // Tidy View: Trending rows and the Genres / Directors folders instead of the groups.
                val visibleUids = visible.mapTo(HashSet()) { it.uid }
                // Adult groups (by name, as parental controls see them) only go in the Adult
                // folder, and only while they're shown (not locked); never in genres, Trending or Directors.
                fun adultGroup(c: VodCategory) = ParentalControls.isAdult(c.name) ||
                    user.vodGroupNames[c.uid]?.let { ParentalControls.isAdult(it) } == true
                tidyAdult = visible.filter { adultGroup(it) }.map { it.uid }.toSet()
                // Adult titles in ordinary groups: in the Adult folder only while adult content isn't locked.
                tidyAdultLocked = ParentalControls.adultLocked(s)
                tidyAdultTitles = !tidyAdultLocked
                // Locked adult groups (not ones this profile hid): the Adult card still shows, with a lock.
                tidyAdultHidden = cats.any { c ->
                    adultGroup(c) && c.uid !in visibleUids && !user.hidesVodCategory(c.uid) &&
                        c.playlistId !in user.hiddenPlaylists && (picked == null || c.playlistId == picked)
                }
                // Titles in adult groups are marked adult, except regular movies and shows (TMDB
                // knows them): those go in their genres like any other title.
                // If they couldn't be checked, adult groups are left out of everything as before.
                val marked = repository.tagAdultTitles(cats.filter { adultGroup(it) }.mapTo(HashSet()) { it.uid })
                if (marked > 0) adultRev++
                tidyExclude = cats.asSequence().filter { (it.uid !in visibleUids || (marked < 0 && it.uid in tidyAdult)) && (picked == null || it.playlistId == picked) }.map { it.uid }.toSet()
                tidyPlaylist = picked
                tidyHidden = user.vodTidyHidden
                tidyStamp = "${repository.version.value}|${s.vodHideNonEnglish}|${s.vodMergeDuplicates}|$adultRev"
                val built = buildTidy(visible)
                homeGroups = built.groups.map { it to it.name }
                collections = built.collections
                tidyExtra = built.extra
            } else {
                homeGroups = visible.map { it to groupNames.display(it.name, user.vodGroupNames[it.uid]) }
            }
            // Before anything is highlighted, the header names the first group's playlist.
            if (focusedPlaylist.value == null) focusedPlaylist.value = homeGroups.firstOrNull()?.first?.playlistId
            // Keep usable rows while refreshing. Removed, hidden and locked groups are
            // dropped immediately; Home's separately configured VOD rows have their own keys.
            val shownGroups = homeGroups.map { it.first }
            val allowed = shownGroups.mapTo(HashSet()) { it.uid }
            val readSpecs = shownGroups.associate { c -> c.uid to HomeRowReadSpec(repository.version.value, c,
                VodSort.parse(user.vodSorts[c.uid]) ?: VodSort.parse(s.vodDefaultSort) ?: (VodSort.DEFAULT to 1L),
                s.vodMergeDuplicates, s.vodHideNonEnglish, tidyExtra[c.uid].orEmpty() + "|" + (if (TidyIds.isTidy(c)) "${tidyExclude.hashCode()}|$tidyPlaylist" else "0")) }
            val changed = readSpecs.filter { (uid, spec) -> homeReadSpecs[uid] != spec }.keys
            if (homeReadSpecs.isNotEmpty() && homeReadSpecs != readSpecs) {
                // A saved far-card position belongs to its old query. Re-anchor only
                // once the first row in this tab has its authoritative replacement;
                // unchanged re-entry keeps every prefix and focus snapshot intact.
                homeFocusRow = if (tidyOn) shownGroups.firstOrNull()?.uid
                    else visible.firstOrNull { it.kind == OnDemandHomeTab.last }?.uid ?: visible.firstOrNull()?.uid
                homeFocusResetRow = homeFocusRow?.takeIf { it in changed }
                if (homeFocusResetRow == null) resetHomePageFocus()
            }
            homeReadSpecs.clear()
            homeReadSpecs.putAll(readSpecs)
            homeRowCache.keys.retainAll(allowed)
            homeRowVersions.keys.retainAll(allowed + homeRowSpecs.map { homeRowKey(it.rowId) })
            homeItems.keys.filter { !it.startsWith("homerow:") && it !in allowed }.forEach { homeItems.remove(it) }
            homeFocusedUid = homeLastFocusedUid?.takeIf { homeItemByUid(it) != null }
            homeRefreshNeeded.retainAll(allowed)
            homeRefreshNeeded.addAll(changed)
            homeReadFailures.clear()
            homeEnded.retainAll(allowed)
            homeEnded.removeAll(homeRefreshNeeded)
            homeRead.keys.retainAll(allowed)
            homeRead.keys.removeAll(homeRefreshNeeded)
            homeSorts = user.vodSorts
            val rows = buildHomeRows()
            val pending = pendingHomeKinds(rows)
            val labels = groupLabels?.takeIf { it !== labelsBeforeRead } ?: (groupNames to user.vodGroupNames)
            homeGroups = homeGroups.map { (c, n) -> c to if (TidyIds.isTidy(c)) n else labels.first.display(c.name, labels.second[c.uid]) }
            // A page that was stopped partway (left, or started over) is never shown: it would
            // look empty ("Nothing to show yet").
            if (generation != homeGeneration) return@launch
            _home.value = withGroupLabels(VodHomeState(rows = rows, groups = entries, loading = rows.isEmpty() && pending.isNotEmpty(), pendingKinds = pending,
                availableKinds = visible.mapTo(mutableSetOf()) { it.kind },
                tidy = tidyOn, tidyKnown = true, collections = collections, emptyFolders = emptyFolders()), labels)
            if (generation != homeGeneration) return@launch
            // Only a screenful per tab initially. Each completed row is published; more
            // groups follow the focused row instead of loading hundreds before first paint.
            VodKind.entries.forEach { requestHomeWindow(it, homeFocusRow) }
            warmHomeWorkingSet()
            // Something new came in while this page was worked out: redraw it once now.
            if (tidyRedrawPending && tidyOn) {
                tidyRedrawPending = false
                viewModelScope.launch { if (homeActive && generation == homeGeneration && _home.value.tidy) loadHome() }
            }
          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            if (generation == homeGeneration) {
                _home.value = _home.value.copy(loading = false, pendingKinds = emptySet())
                android.util.Log.w("OnDemand", "Could not load home groups", e)
            }
          }
        }
    }

    // ---- Tidy View

    /** Tidy View's reads: what's left out (hidden, locked, other playlists), the one playlist, the catalog version. */
    @Volatile internal var tidyExclude: Set<String> = emptySet()
    @Volatile internal var tidyPlaylist: String? = null
    /** Adult groups that are showing (not locked): Tidy View's Adult folder. */
    @Volatile internal var tidyAdult: Set<String> = emptySet()
    @Volatile internal var tidyAdultTitles = false
    @Volatile internal var tidyAdultLocked = false
    @Volatile private var tidyAdultHidden = false

    @Volatile internal var tidyStamp: String = ""
    /** Goes up when titles' adult marks change, so Tidy View's rows are worked out again. */
    @Volatile private var adultRev = 0
    /** Tidy View parts switched off ("part:<id>") and hidden genres / directors (folder ids), for this profile. */
    @Volatile internal var tidyHidden: Set<String> = emptySet()
    /** Every genre's and director's name by folder id (also hidden ones), for the hidden list in the settings. */
    @Volatile internal var tidyAllNames: Map<String, Pair<String, Boolean>> = emptyMap()
    /** Tidy View's lists changed while the page was being worked out (redrawn when it's done). */
    @Volatile private var tidyRedrawPending = false

    /** Like runCatching, but a stopped page stays stopped (its reads aren't taken as "nothing found"). */
    private inline fun <T> tidyTry(block: () -> T): T? = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("OnDemand", "Tidy View read failed", e)
        null
    }

    private class TidyBuild(
        val groups: List<VodCategory>,
        val collections: List<com.nuvio.tv.domain.model.Collection>,
        /** Per group, what its titles depend on besides the catalog (the trending list, a director's films). */
        val extra: Map<String, String>
    )

    /**
     * Tidy View's rows and folders: Trending Movies, Trending Series, then the Genres collection
     * (one folder per genre, movies and series) and the Directors collection. Everything here
     * comes from lists kept on the device, so the page doesn't wait for TMDB.
     */
    private suspend fun buildTidy(visible: List<VodCategory>): TidyBuild {
        val kinds = VodKind.entries.filter { k -> visible.any { it.kind == k } }
        val folderNames = LinkedHashMap<String, String>()
        val folderCounts = HashMap<String, Int>()
        val groups = ArrayList<VodCategory>()
        val extra = HashMap<String, String>()
        val trendRows = HashMap<VodKind, TidyViewSource.TrendRow>()
        // Genres: one short, fixed list (TidyGenres), each title's genres worked out in the
        // background. The very first time, the page waits a little for that (alongside Trending)
        // and otherwise shows a "Sorting" card until it's done, never a half-sorted list.
        val genresReady = kotlinx.coroutines.coroutineScope {
            val ready = async { tidyTry { tidy.genresReady(TIDY_FIRST_SORT_WAIT_MS) } ?: true }
            tidyTry { tidy.warmLists() }
            // Trending, Popular and Top Rated: a Movies row and a Series row each.
            for (which in TidyList.entries) for (k in kinds) {
                if (TidyParts.of(which) in tidyHidden) continue
                val row = tidyTry { tidy.listRow(which, k, tidyExclude, tidyPlaylist, tidyStamp) } ?: continue
                if (row.items.isEmpty()) continue
                if (which == TidyList.TRENDING) trendRows[k] = row
                val series = k == VodKind.SERIES
                val c = TidyIds.list(which, k, str(when (which) {
                    TidyList.TRENDING -> if (series) R.string.iptv_od_trending_series else R.string.iptv_od_trending_movies
                    TidyList.POPULAR -> if (series) R.string.iptv_od_popular_series else R.string.iptv_od_popular_movies
                    TidyList.TOP_RATED -> if (series) R.string.iptv_od_top_rated_series else R.string.iptv_od_top_rated_movies
                }))
                groups += c
                extra[c.uid] = "${row.items.size}:${row.items.firstOrNull()?.uid}:${row.items.lastOrNull()?.uid}"
            }
            ready.await()
        }
        val genresOn = TidyParts.GENRES !in tidyHidden
        // Only genres this playlist really has titles in are shown.
        val counts = kinds.associateWith { k ->
            (if (genresReady && genresOn) tidyTry { tidy.genreCounts(k, tidyExclude, tidyPlaylist) } else null)
                ?.takeIf { it.size == TidyGenres.ALL.size + 1 } ?: IntArray(TidyGenres.ALL.size + 1)
        }
        val lang = com.nuvio.tv.LocaleCache.localeTag.takeIf { it != com.nuvio.tv.LocaleCache.UNSET && it.isNotBlank() }
            ?: java.util.Locale.getDefault().toLanguageTag()
        val local = tidyTry { tidy.genreNames(lang) } ?: emptyMap()
        fun shown(g: TidyGenres.Genre) = local[g.en.lowercase()]
            // TMDB has no name in this language: upstream Nuvio's own genre names, already
            // translated, instead of the English fallback.
            ?: localizedGenreLabel(appContext.withAppLocale(), g.en)
        val stamp = tidy.genreStamp.toString()
        val shownGenres = TidyGenres.ALL
            .map { g -> g to kinds.sumOf { counts[it]!![g.bit] } }
            .filter { it.second > 0 }
            .map { it.first }
            // Ones you hid (hold OK on the card) stay out.
            .filter { TidyIds.genreFolder(it) !in tidyHidden }
            // A to Z by the name shown (in the app's language); Other stays last.
            .sortedWith(compareBy(java.text.Collator.getInstance().apply { strength = java.text.Collator.PRIMARY }) { shown(it) })
        // Each card its own picture: the backdrop of a trending title in that genre (yours first,
        // else any of this week's trending ones), never one another card already has. Genres
        // with the fewest pictures to pick from choose first.
        val trendTitles = trendRows.values.flatMap { row ->
            row.items.mapIndexedNotNull { i, item -> row.backdrops.getOrNull(i)?.let { Triple(i, item.tidyGenres ?: 0, it) } }
        }.sortedBy { it.first }
        val tmdbTrends = kinds.flatMap { k -> (tidyTry { tidy.trending(k) } ?: emptyList()).withIndex().map { it } }
            .sortedBy { it.index }.mapNotNull { (_, t) -> t.backdrop?.let { t.genres to it } }
        fun pictures(mask: Int): List<String> =
            (trendTitles.filter { it.second and mask != 0 }.map { it.third } + tmdbTrends.filter { it.first and mask != 0 }.map { it.second }).distinct()
        val used = HashSet<String>()
        val covers = HashMap<String, String?>()
        val choices = shownGenres.associateWith { pictures(it.mask) }
        shownGenres.sortedBy { choices[it]!!.size }.forEach { g ->
            val pick = choices[g]!!.firstOrNull { it !in used } ?: choices[g]!!.firstOrNull()
            pick?.let { used += it }
            covers[g.key] = pick
        }
        val genreFolders = ArrayList<com.nuvio.tv.domain.model.CollectionFolder>()
        if (!genresReady && genresOn && kinds.isNotEmpty()) {
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.SORTING_FOLDER, title = str(R.string.iptv_od_sorting_genres),
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null),
                heroDescription = str(R.string.iptv_od_sorting_genres_info)
            )
        }
        shownGenres.forEach { g ->
            val name = shown(g)
            kinds.forEach { k ->
                if (counts[k]!![g.bit] > 0) {
                    val c = TidyIds.genre(k, g.key, str(if (k == VodKind.SERIES) R.string.iptv_od_trending_genre_series else R.string.iptv_od_trending_genre_movies, name))
                    groups += c
                    extra[c.uid] = stamp
                }
            }
            folderNames[TidyIds.genreFolder(g)] = name
            folderCounts[TidyIds.genreFolder(g)] = kinds.sumOf { counts[it]!![g.bit] }
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.genreFolder(g), title = name, heroBackdropUrl = covers[g.key],
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(g.key)
            )
        }
        // Other: titles in none of those genres.
        val otherName = str(R.string.iptv_od_other)
        val otherKinds = if (TidyIds.OTHER_FOLDER in tidyHidden) emptyList() else kinds.filter { k -> counts[k]!![TidyGenres.ALL.size] > 0 }
        if (otherKinds.isNotEmpty()) {
            otherKinds.forEach { k ->
                val c = TidyIds.other(k, str(if (k == VodKind.SERIES) R.string.iptv_od_series else R.string.iptv_od_movies))
                groups += c
                extra[c.uid] = stamp
            }
            val cover = pictures(-1).firstOrNull { it !in used }
            folderNames[TidyIds.OTHER_FOLDER] = otherName
            folderCounts[TidyIds.OTHER_FOLDER] = otherKinds.sumOf { counts[it]!![TidyGenres.ALL.size] }
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.OTHER_FOLDER, title = otherName, heroBackdropUrl = cover,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null)
            )
        }
        // Adult: last, only while parental controls let its groups show.
        val adultOn = genresOn && TidyIds.ADULT_FOLDER !in tidyHidden
        val adultKinds = if (!adultOn) emptyList() else kinds.filter { k ->
            (tidyAdultTitles || tidyAdult.any { it.startsWith(k.key + ":") }) && (tidyTry {
                repository.items(k, null, tidyExclude - tidyAdult, false, 1, 0, playlist = tidyPlaylist, tidy = adultFilter())
            } ?: emptyList()).isNotEmpty()
        }
        // Locked: the card alone (no rows, no picture), when there's adult content behind the lock.
        val adultBehindLock = adultOn && tidyAdultLocked && (tidyAdultHidden || kinds.any { k ->
            (tidyTry { repository.items(k, null, tidyExclude - tidyAdult, false, 1, 0, playlist = tidyPlaylist,
                tidy = TidyFilter(adult = true, adultTitles = true)) } ?: emptyList()).isNotEmpty()
        })
        if (adultBehindLock) {
            val adultName = str(R.string.iptv_od_adult)
            folderNames[TidyIds.ADULT_FOLDER] = adultName
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.ADULT_FOLDER, title = adultName,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null), textCardLocked = true
            )
        } else if (adultKinds.isNotEmpty()) {
            val adultName = str(R.string.iptv_od_adult)
            adultKinds.forEach { k ->
                val c = TidyIds.adult(k, str(if (k == VodKind.SERIES) R.string.iptv_od_series else R.string.iptv_od_movies))
                groups += c
                extra[c.uid] = "${tidyAdult.sorted().hashCode()}|$tidyAdultTitles"
            }
            folderNames[TidyIds.ADULT_FOLDER] = adultName
            genreFolders += com.nuvio.tv.domain.model.CollectionFolder(
                id = TidyIds.ADULT_FOLDER, title = adultName,
                tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null)
            )
        }
        // Directors: movies only (worked out in the background, a few hundred TMDB requests).
        val directorsOn = TidyParts.DIRECTORS !in tidyHidden
        val directors = (if (VodKind.MOVIE in kinds && directorsOn) tidyTry { tidy.directorsIn(tidyExclude, tidyPlaylist) } ?: emptyList() else emptyList())
            .filter { "dir${it.first.id}" !in tidyHidden }
        // Names for the settings' hidden list (genres in the app's language, directors by name).
        tidyAllNames = buildMap {
            TidyGenres.ALL.forEach { put(TidyIds.genreFolder(it), shown(it) to false) }
            put(TidyIds.OTHER_FOLDER, str(R.string.iptv_od_other) to false)
            put(TidyIds.ADULT_FOLDER, str(R.string.iptv_od_adult) to false)
            if (tidyHidden.any { it.startsWith("dir") }) (tidyTry { tidy.directors() } ?: emptyList()).forEach { put("dir${it.id}", it.name to true) }
        }
        val directorWord = str(R.string.cast_role_director)
        // The very first look for directors (a few hundred TMDB lookups): a card says so meanwhile.
        val findingDirectors = directors.isEmpty() && directorsOn && VodKind.MOVIE in kinds && tidy.directorsPending()
        val directorFolders = if (findingDirectors) listOf(com.nuvio.tv.domain.model.CollectionFolder(
            id = TidyIds.FINDING_FOLDER, title = str(R.string.iptv_od_finding_directors),
            tileShape = com.nuvio.tv.domain.model.PosterShape.LANDSCAPE, textCardTint = TidyGenres.tint(null),
            heroDescription = str(R.string.iptv_od_finding_directors_info)
        )) else directors.map { (d, owned) ->
            val c = TidyIds.director(d, owned)
            groups += c
            extra[c.uid] = owned.toString()
            folderNames["dir${d.id}"] = d.name
            folderCounts["dir${d.id}"] = owned
            // The headshot is the card; the page's top shows a wide picture from one of their films
            // (a tall headshot there only showed the top of their head).
            com.nuvio.tv.domain.model.CollectionFolder(
                id = "dir${d.id}", title = d.name, coverImageUrl = d.photo, heroBackdropUrl = d.backdrop,
                tileShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
                // While highlighted, the top shows who they are: born (and died), where, and their story.
                heroDescription = d.bio, heroTypeText = directorWord, heroPlaceText = d.place,
                heroYearText = d.born?.take(4)?.let { b -> d.died?.take(4)?.let { "$b–$it" } ?: b }
            )
        }
        val collections = buildList {
            if (genreFolders.isNotEmpty()) add(com.nuvio.tv.domain.model.Collection(id = TidyIds.GENRES, title = str(R.string.iptv_od_genres), folders = genreFolders))
            if (directorFolders.isNotEmpty()) add(com.nuvio.tv.domain.model.Collection(id = TidyIds.DIRECTORS, title = str(R.string.iptv_od_directors), folders = directorFolders))
        }
        tidyFolderNames = folderNames
        tidyFolderCounts = folderCounts
        return TidyBuild(groups, collections, extra)
    }

    /** One line of Tidy View's part of the On Demand settings: a part with its switch. */
    data class TidyPart(val id: String, val label: String, val on: Boolean)
    /** Something hidden in Tidy View: a genre or a director (its folder id), with its name. */
    data class TidyHiddenEntry(val id: String, val name: String, val director: Boolean)
    data class TidySettings(val parts: List<TidyPart>, val hidden: List<TidyHiddenEntry>)

    /** Tidy View's folders' names, by folder id (the folder page's title). */
    @Volatile internal var tidyFolderNames: Map<String, String> = emptyMap()

    /** One playlist in the picker: hidden ones are listed dimmed, with the reason, and can't be picked. */
    data class VodPlaylistChoice(val id: String, val name: String, val detail: String, val hidden: Boolean)

    internal val _playlistChoices = MutableStateFlow<List<VodPlaylistChoice>>(emptyList())
    /** Playlists with movies or series; the picker only shows when there are two or more. */
    val playlistChoices: StateFlow<List<VodPlaylistChoice>> = _playlistChoices.asStateFlow()
    internal val _pickedPlaylist = MutableStateFlow<String?>(null)
    /** The playlist shown on the page, or null for every playlist. */
    val pickedPlaylist: StateFlow<String?> = _pickedPlaylist.asStateFlow()

    /** Stop optional page work as soon as navigation takes the user away. */
    fun stopHome() {
        homeActive = false
        ++homeGeneration
        homeLoadJob?.cancel()
        homeInitialJobs.values.toList().forEach { it.cancel() }
        homeInitialJobs.clear()
        homeMoreJobs.values.toList().forEach { it.cancel() }
        homeMoreJobs.clear()
        homeEnrichJob?.cancel()
        homeFocusJob?.cancel()
        homeWarmJob?.cancel()
        homeWarmAnchor = null
        homeFocusedUid = null
        retryJob?.cancel()
        viewModelScope.launch { updateHomeRows() }
    }

    /** More titles for one group, as you scroll along it. */
    fun loadMoreHome(uid: String) {
        if (uid in homeRefreshNeeded) return
        if (uid in homeEnded) return
        val (c, _) = homeGroups.firstOrNull { it.first.uid == uid } ?: return
        // One page at a time per group (scrolling asks again and again near the end).
        if (!homeLoadingMore.add(uid)) return
        val generation = homeGeneration
        val revision = repository.version.value
        homeMoreJobs[uid] = viewModelScope.launch {
          try {
            val have = homeItems[uid].orEmpty()
            val (sort, seed) = sortOf(uid)
            // Read on from where the catalog left off (not from how many are shown: titles
            // dropped as duplicates would otherwise be read again, page after page).
            var offset = homeRead[uid] ?: have.size
            // A page where every title was already shown (copies of earlier ones) added nothing,
            // and the row never asked for more again: it stopped there (30 titles out of
            // hundreds). Keep reading until there's something new, or the group has ended.
            var more: List<VodItem>
            var pages = 0
            var ended = uid in homeEnded
            while (true) {
                val raw = readHomePage(c, HOME_PAGE, offset, sort, seed)
                offset += raw.size
                if (raw.size < HOME_PAGE) ended = true
                more = dedupe(have, raw)
                if (more.isNotEmpty() || ended || ++pages >= 40) break
            }
            primePosters(more)
            if (generation != homeGeneration || revision != repository.version.value || sortOf(uid) != (sort to seed)) return@launch
            homeRead[uid] = offset
            if (ended) homeEnded += uid
            appendHomeItems(uid, more)
            updateHomeRows()
            enrichHome()
          } finally {
            homeLoadingMore.remove(uid)
            if (homeMoreJobs[uid] === coroutineContext[Job]) homeMoreJobs.remove(uid)
          }
        }
    }

    private val homeLoadingMore = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** How many catalog rows each group has read so far (its next page starts there). */
    internal val homeRead = java.util.concurrent.ConcurrentHashMap<String, Int>()

    // ------------------------------------------------------------------ sorting

    /** The sort picked for each group (saved), as last loaded. */
    @Volatile internal var homeSorts: Map<String, String> = emptyMap()

    internal var seeAllJob: kotlinx.coroutines.Job? = null

    internal val retryLater = java.util.concurrent.atomic.AtomicBoolean(false)
    internal var retryJob: Job? = null

    /** Provider pictures saved on the device, by title (see [VodPictures]). */
    internal val icons = com.nuvio.tv.livetv.data.boundedCache<String, String>(HOME_DETAIL_ITEMS)

    internal val homePublishVersion = java.util.concurrent.atomic.AtomicLong()

    /** One On Demand row added to Home: what it shows (see HomeLiveRow.source) and how many titles. */
    data class HomeScreenRowSpec(val rowId: String, val source: String, val limit: Int, val name: String, val wide: Boolean = false)

    @Volatile internal var homeRowSpecs: List<HomeScreenRowSpec> = emptyList()
    @Volatile internal var homeScreenRowsActive = false
    @Volatile internal var homeRowsGeneration = 0
    internal val homeRowsPending = LinkedHashSet<String>()
    internal val homeRowMoreJobs = HashMap<String, Job>()
    internal val homeRowKinds = ConcurrentHashMap<String, VodKind>()
    internal var homeRowsJob: Job? = null
    internal val _homeScreenRows = MutableStateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>>(emptyMap())
    internal var homeScreenPosterPattern: String? = null

    /** Home's On Demand rows as Nuvio catalog rows, by row id (a row with no titles is left out). */
    val homeScreenRows: StateFlow<Map<String, com.nuvio.tv.domain.model.CatalogRow>> = _homeScreenRows

    /** The catalog's version: changes when a playlist's movies and series are read again. */
    val catalogVersion: StateFlow<Int> = repository.version

    /**
     * Loads Home's On Demand rows: each one's first titles (a group, or the newest movies or
     * series), with posters found the same way as on the On Demand page. Hidden and locked
     * groups show nothing (their row is left off Home).
     */
    fun loadHomeScreenRows(specs: List<HomeScreenRowSpec>) {
        homeRowSpecs = specs
        homeRowsPending.clear()
        homeRowsPending.addAll(specs.map { it.rowId })
        readHomeScreenRows(specs)
    }

    /** Release optional Home detail ownership while its navigation entry is retained. */
    fun stopHomeScreenRows() {
        homeScreenRowsActive = false
        ++homeRowsGeneration
        homeRowsJob?.cancel()
        homeRowMoreJobs.values.toList().forEach { it.cancel() }
        homeRowMoreJobs.clear()
        homeFocusJob?.cancel()
        homeWarmJob?.cancel()
        retryJob?.cancel()
        homeWarmAnchor = null
        homeFocusedUid = null
        viewModelScope.launch { publishHomeScreenRows() }
    }

    fun resumeHomeScreenRows() {
        homeScreenRowsActive = true
        homeFocusedUid = homeLastFocusedUid?.takeIf { homeItemByUid(it) != null }
        homeWarmAnchor = null
        if (homeRowsPending.isNotEmpty()) readHomeScreenRows(homeRowSpecs) else warmHomeWorkingSet()
    }

    /** How far each Home row has read, which rows have no more, and which are loading more. */
    internal val homeRowRead = ConcurrentHashMap<String, Int>()
    internal val homeRowEnded = ConcurrentHashMap.newKeySet<String>()
    private val homeRowLoading = ConcurrentHashMap.newKeySet<String>()

    /**
     * More titles for a Home row set to show all of them, as you scroll along it (like your
     * addons' rows): the next page, read on from where the last one ended.
     */
    fun loadMoreHomeScreenRow(catalogId: String) {
        val rowId = catalogId.removePrefix("home:")
        val spec = homeRowSpecs.firstOrNull { it.rowId == rowId } ?: return
        if (spec.limit != 0 || rowId in homeRowEnded || !homeRowLoading.add(rowId)) return
        val generation = homeRowsGeneration
        val revision = repository.version.value
        homeRowMoreJobs[rowId] = viewModelScope.launch {
            try {
                val user = prefs.userState.first()
                val s = prefs.settings.first()
                val cats = repository.categories(VodKind.MOVIE) + repository.categories(VodKind.SERIES)
                val excluded = user.vodHiddenCategories + cats.filter { c ->
                    c.playlistId in user.hiddenPlaylists ||
                        ParentalControls.isLocked("vod:${c.uid}", c.name, s, user.lockedGroups)
                }.map { it.uid }
                val key = homeRowKey(rowId)
                val have = homeItems[key].orEmpty()
                var offset = homeRowRead[rowId] ?: have.size
                var more: List<VodItem>
                var pages = 0
                var ended = rowId in homeRowEnded
                // A page of copies of titles already shown adds nothing: keep reading until
                // there's something new or the row has ended.
                while (true) {
                    val (_, raw) = readHomeRow(spec, offset, HOME_PAGE, user, s, cats, excluded, s.vodMergeDuplicates)
                    offset += raw.size
                    if (raw.size < HOME_PAGE) ended = true
                    more = dedupe(have, withoutRemovedFromHome(raw, user, spec))
                    if (more.isNotEmpty() || ended || ++pages >= 20) break
                }
                primePosters(more)
                if (generation != homeRowsGeneration || revision != repository.version.value) return@launch
                homeRowRead[rowId] = offset
                if (ended) homeRowEnded += rowId
                appendHomeItems(key, more)
                publishHomeScreenRows()
                enrichAll(more)
            } finally {
                homeRowLoading.remove(rowId)
                if (homeRowMoreJobs[rowId] === coroutineContext[Job]) homeRowMoreJobs.remove(rowId)
            }
        }
    }

    /** Titles whose full details (clear logo etc.) were already fetched. */
    internal val homeDetailed = VodHomeSet(HOME_DETAIL_ITEMS)
    /** Each match's addon and type, to fetch its full details. */
    internal val homeHits: VodHomeCache<com.nuvio.tv.livetv.data.LiveTvPosterResolver.Hit> = VodHomeCache(HOME_DETAIL_ITEMS, HOME_DETAIL_CHARS,
        weight = { homeMetaChars(it.meta) }, pinned = { homeFocusedUid }, removed = { uid -> homeMatched.remove(uid) }, lock = homeCacheLock)

    internal var homeFocusJob: Job? = null
    @Volatile internal var homeFocusedUid: String? = null
    @Volatile internal var homeLastFocusedUid: String? = null

    /** Cached details stay immediate; network work follows settled remote focus. */
    fun focusHome(metaId: String, rowHint: String? = null) {
        val uid = VodHomeIds.uidOf(metaId) ?: return
        uid.split(':').getOrNull(1)?.let { focusedPlaylist.value = it }
        if (rowHint != null) focusHomeRow(rowHint)
        val item = homeItemByUid(uid) ?: return
        val row = rowHint ?: homeFocusRow?.takeIf { (homeItems[it] as? VodHomeItems)?.containsUid(uid) == true }
            ?: homeItemRows[uid] ?: "${item.kind.key}:${item.playlistId}:${item.categoryId}"
        homeItemRows[uid] = row
        if (homeFocusRow != row) focusHomeRow(row)
        if (homeFocusedUid == uid && homeFocusJob?.isActive == true) return
        homeFocusJob?.cancel()
        homeFocusedUid = uid
        homeLastFocusedUid = uid
        val detailsDropped = homeMatched.rebalance()
        val hitsDropped = homeHits.rebalance()
        homeFullItems.rebalance()
        if (detailsDropped || hitsDropped) viewModelScope.launch { updateHomeRows() }
        val at = (homeItems[row] as? VodHomeItems)?.position(uid) ?: 0
        val warmAnchor = "$row:${at.coerceAtLeast(0) / HOME_PAGE}"
        if (homeWarmAnchor != warmAnchor) {
            homeWarmAnchor = warmAnchor
            warmHomeWorkingSet()
        }
        homeFocusJob = viewModelScope.launch {
          try {
            if (uid !in homeDetailed) kotlinx.coroutines.delay(180)
            primePosters(listOf(item))
            if (refreshPictures(listOf(item))) updateHomeRows()
            if (uid in homeDetailed) return@launch
            homeTried += uid
            if (!homeMatched.containsKey(uid) || !homeHits.containsKey(uid)) enrichOne(item, urgent = true)
            if (!homeMatched.containsKey(uid)) {
                savePictures(listOf(item))
                return@launch
            }
            updateHomeRows()
            // Then the full details (clear logo…) for the hero.
            fetchDetails(uid)
            updateHomeRows()
          } catch (e: kotlinx.coroutines.CancellationException) {
            if (uid !in homeDetailed) homeTried.remove(uid)
            throw e
          }
        }
    }

    /** The matching title in your addons behind a card (its real id: trailers, like on Home). */
    fun matchedMeta(metaId: String): com.nuvio.tv.domain.model.MetaPreview? =
        VodHomeIds.uidOf(metaId)?.let { homeMatched[it] }

    // ------------------------------------------------------------ watched marks and the options menu

    /** Nuvio's watched movies and fully watched series, for the watched mark on cards (as on Home). */
    val watched: StateFlow<Pair<Set<String>, Set<String>>> = kotlinx.coroutines.flow.combine(
        watchProgressRepository.observeWatchedMovieIds(),
        watchedSeriesStateHolder.fullyWatchedSeriesIds
    ) { movies, series -> movies to series }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet<String>() to emptySet())

    /**
     * Whether a card's title is watched in Nuvio. Cards carry On Demand's own ids, so this looks
     * at the title it was matched to in your addons (and its IMDb id).
     */
    fun isWatched(card: com.nuvio.tv.domain.model.MetaPreview, sets: Pair<Set<String>, Set<String>>): Boolean {
        val uid = VodHomeIds.uidOf(card.id) ?: return false
        val ids = sets.let { if (card.apiType.equals("series", ignoreCase = true)) it.second else it.first }
        if (ids.isEmpty()) return false
        val m = homeMatched[uid]
        val retainedMatch = homeMatchId(uid)
        return (retainedMatch != null && retainedMatch in ids) || (card.imdbId?.let { it in ids } == true) || (m?.id != null && m.id in ids) ||
            (m?.imdbId != null && m.imdbId in ids) ||
            imdbIds[uid]?.takeIf { it.isNotBlank() }?.let { it in ids } == true
    }

    /**
     * Trailers for the On Demand page, found with Nuvio's own trailer service but kept here,
     * apart from Home's. (Borrowing Home's left Home holding On Demand's trailer: Home's hero
     * kept its picture, and two trailer players ran at once until Android closed the app.)
     * Keyed by the card's id.
     */
    val trailerUrls = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val trailerAudioUrls = androidx.compose.runtime.mutableStateMapOf<String, String>()
    internal val trailerMisses = java.util.Collections.synchronizedSet(HashSet<String>())
    internal var trailerJob: kotlinx.coroutines.Job? = null

    /** Changes when an On Demand title's saved place changes (Continue Watching On Demand refreshes). */
    val continueChanges: kotlinx.coroutines.flow.Flow<Int> = watchProgressRepository.allProgress
        .map { list -> list.filter { VodHomeIds.uidOf(it.contentId) != null }.map { it.contentId to it.lastWatched }.hashCode() }
        .distinctUntilChanged()

    /** Where each started On Demand title was left (by item uid), for Continue Watching On Demand. */
    internal val continueAt = ConcurrentHashMap<String, com.nuvio.tv.domain.model.WatchProgress>()

    /** The title behind a card (for opening it). */
    fun homeItem(metaId: String): VodItem? {
        val uid = VodHomeIds.uidOf(metaId) ?: return null
        return homeItemByUid(uid)
    }

    /** Manage VOD Groups: save which groups show, their order and names, then rebuild. */
    fun saveGroups(entries: List<VodGroupEntry>, tidyHidden: Set<String>? = null) {
        viewModelScope.launch {
            // Tidy View's part of the settings (only shown while it's on).
            if (tidyHidden != null && tidyHidden != this@OnDemandViewModel.tidyHidden) {
                this@OnDemandViewModel.tidyHidden = tidyHidden
                prefs.setVodTidyHidden(tidyHidden)
            }
            prefs.saveVodGroups(
                hidden = entries.filter { !it.visible }.map { it.uid }.toSet(),
                order = entries.map { it.uid },
                names = entries.filter { it.name.isNotBlank() && (it.manuallyNamed || it.name != it.defaultName) }.associate { it.uid to it.name }
            )
            prefs.setVodSorts(entries.mapNotNull { e -> e.sort?.let { e.uid to it } }.toMap())
            loadHome()
        }
    }

    override fun onCleared() {
        ++homeGeneration
        ++homeRowsGeneration
        homeActive = false
        homeScreenRowsActive = false
        homeFocusedUid = null
        homeLastFocusedUid = null
        homeItems.clear()
        homeFullItems.clear()
        homeMatched.clear()
        homeHits.clear()
        homeRowCache.clear()
        super.onCleared()
    }

    internal companion object {
        const val HOME_PAGE = 30
        const val HOME_PREFETCH_ROWS = 4
        /** The very first Tidy View open waits this long for titles to be sorted into genres. */
        const val TIDY_FIRST_SORT_WAIT_MS = 10_000L
        const val HOME_DETAIL_ITEMS = 512
        const val HOME_DETAIL_CHARS = 1_048_576L
        internal val AFTER_SEPARATOR = Regex("""^.{1,40}?\s(?:-|–|—|:)\s+(.+)$""")
        internal val YEAR = Regex("""\b(19|20)\d{2}\b""")
        const val ENRICH_PER_ROW = 12
        /** Titles looked up at once for posters. */
        const val ENRICH_AT_ONCE = 4
        /** The sort you picked, kept while the app is open. */
        @Volatile var lastSort: VodSort = VodSort.DEFAULT
        const val PAGE = 120
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        /** Paused lookups (your addons kept failing) are tried again after this. */
        const val RETRY_AFTER_MS = 75_000L
        /** Titles per Home row given full details (backdrop, logo) ahead of being highlighted. */
        const val HOME_ROW_DETAILS = 10
        /** Continue Watching On Demand set to show all: everything you've started, up to this many. */
        const val CONTINUE_ALL = 200
    }
}

/**
 * Lets a closed page's work stop: [runCatching] also catches the "cancelled" signal, and work
 * that carried on after it ran on the main thread until the app froze.
 */
internal fun <T> Result<T>.rethrowCancel(): Result<T> {
    exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
    return this
}

/** Takes one result from each login in turn (their own order kept), so no single login crowds out the rest. */
internal fun interleaveByPlaylist(items: List<VodItem>): List<VodItem> {
    if (items.size < 2) return items
    val groups = items.groupBy { it.playlistId }.values.map { it.iterator() }
    if (groups.size < 2) return items
    val out = ArrayList<VodItem>(items.size)
    while (out.size < items.size) for (g in groups) if (g.hasNext()) out += g.next()
    return out
}
