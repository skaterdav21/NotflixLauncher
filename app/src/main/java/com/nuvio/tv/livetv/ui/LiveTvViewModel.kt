package com.nuvio.tv.livetv.ui

import com.nuvio.tv.livetv.data.menuPrograms
import com.nuvio.tv.livetv.data.indexedSavedGroup
import com.nuvio.tv.livetv.data.programDetails
import com.nuvio.tv.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.performance.unlessPerformanceMode
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.data.LiveTvStatus
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.record.withRecordingGuideDetails
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.player.LivePlaybackState
import com.nuvio.tv.livetv.player.LiveTvPlaybackController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.livetv.data.ensureRange
import com.nuvio.tv.livetv.data.loadChannelsNow
import com.nuvio.tv.livetv.data.releaseCatchupViewport
import com.nuvio.tv.livetv.data.rememberPriority
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

/** Matches Nuvio's side-menu setting: classic drawer, modern floating panel, or modern with blur. */
enum class LiveMenuStyle { CLASSIC, MODERN, MODERN_BLUR }

/**
 * Counts each time the app is opened (MainActivity created fresh). Android TV usually keeps the
 * app running in the background after Back or Home, so "once per app launch" has to mean once
 * per open, not once per process.
 */
object LiveTvAppOpens {
    @Volatile var count = 0
}

/** In-memory session shared by the guide, the full-screen player and Live TV settings. */
@Singleton
class LiveTvSession @Inject constructor(repository: LiveTvRepository, prefs: LiveTvPreferences) {
    internal val guideFilters by lazy { GuideFilterSession(repository, prefs) }
    val currentGroupId = MutableStateFlow<String?>(null)
    internal var browseReturn: GuideBrowseReturn? = null
    internal var backupReturn: BackupGuideReturn? = null
    /**
     * The order Recently Watched shows while you stay in it. A channel played from that list is
     * saved as the most recent straight away, but the list itself doesn't jump under you: it moves
     * to the top once you've been to another group (or left Live TV) and come back.
     */
    val heldRecent = MutableStateFlow<List<String>?>(null)
    /** The [LiveTvAppOpens.count] that "Start in Full Screen" last ran for. */
    var autoPlayedForOpen = -1
    /** Set when full screen opens, so Back to the guide returns to the channel, not the groups. */
    var returningFromFullscreen = false
    /** Overlay mode off: Left in full screen returns to the guide with the groups open. */
    var openGroupsOnReturn = false
    val collapsedPlaylists = MutableStateFlow<Set<String>>(emptySet())
    /** The saved folded playlists have been loaded into [collapsedPlaylists]. */
    var collapsedLoaded = false
    /** The "closed while starting" note has been shown (once per app launch). */
    var crashNoticeShown = false
}

data class LiveTvUiState(
    val groups: List<ChannelGroup> = emptyList(),
    val selectedGroupId: String = ChannelGroup.ALL,
    val channels: List<LiveChannel> = emptyList(),
    val allVisibleChannels: List<LiveChannel> = emptyList(),
    val stations: GuideStations? = null,
    val selectedRows: GuideStationRows? = null,
    val allRows: GuideStationRows? = null,
    val ungroupedChannels: List<LiveChannel> = channels,
    val hasSources: Boolean = true,
    val searchQuery: String = "",
    /** The guide search is still looking through the stored guide for matching shows (no "no matches" yet). */
    val searchingShows: Boolean = false,
    /** Non-special groups in the order shown, used when the user moves a group. */
    val orderableGroupIds: List<String> = emptyList(),
    val customGroups: List<ChannelGroup> = emptyList(),
    /** Where "back" and fallbacks go: All channels, or the first group when that's hidden. */
    val defaultGroupId: String = ChannelGroup.ALL
) {
    fun rowKey(key: String?, rows: GuideStationRows? = selectedRows): String? =
        if (key == null || stations == null) key else rows?.representative?.get(stations.station(key)) ?: key

    internal fun alternatives(key: String): List<LiveChannel> =
        stations?.let { selectedRows?.alternatives?.get(it.station(ChannelPlacement.baseKeyOf(key))) }.orEmpty()

    /** The group to switch to so [channel] is in the list. */
    fun groupFor(channel: LiveChannel): String =
        if (groups.any { it.id == ChannelGroup.ALL }) ChannelGroup.ALL else channel.groupId
}

/** "Until I stop it" recordings still end after this long, so a forgotten one can't fill the drive. */
private const val UNTIL_STOPPED_MAX_MS = 12 * 60 * 60_000L

/** How long the list must stay the same before the soft-launch copy is written. */
private const val SOFT_LAUNCH_SAVE_DELAY_MS = 4_000L

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    internal val repository: LiveTvRepository,
    internal val prefs: LiveTvPreferences,
    val playback: LiveTvPlaybackController,
    internal val session: LiveTvSession,
    internal val channelStore: com.nuvio.tv.livetv.data.LiveTvChannelStore,
    internal val posterResolver: com.nuvio.tv.livetv.data.LiveTvPosterResolver,
    internal val matcher247: com.nuvio.tv.livetv.data.LiveTv247Matcher,
    layoutPrefs: com.nuvio.tv.data.local.LayoutPreferenceDataStore,
    val recorder: com.nuvio.tv.livetv.record.LiveTvRecorder,
    val scheduler: com.nuvio.tv.livetv.record.LiveTvRecordingScheduler,
    internal val guideProbeProvider: javax.inject.Provider<com.nuvio.tv.livetv.sports.SportsProbeHost>,
    sportsRepository: com.nuvio.tv.livetv.sports.SportsRepository,
    internal val hooks: com.nuvio.tv.livetv.player.LiveTvPlayerHooks,
    internal val titleFixes: com.nuvio.tv.livetv.data.TitleMatchFixes
) : ViewModel(), com.nuvio.tv.livetv.player.LiveTvPlayerHooks.Owner {

    /** A user-facing text in the app's language (notices and recording messages). */
    internal fun string(resId: Int, vararg args: Any): String =
        recorder.appContext.withAppLocale().getString(resId, *args)

    /** Nuvio's side-menu appearance (Layout settings), so Live TV panels can match it. */
    val menuStyle: StateFlow<LiveMenuStyle> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarBlurEnabled.unlessPerformanceMode()
    ) { modern, blur ->
        when {
            com.nuvio.tv.mobile.MobileMode.isPhoneDevice(recorder.appContext) -> LiveMenuStyle.MODERN // A phone or tablet has the modern menu, without its live blur
            !modern -> LiveMenuStyle.CLASSIC
            blur && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S -> LiveMenuStyle.MODERN_BLUR
            else -> LiveMenuStyle.MODERN
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LiveMenuStyle.CLASSIC)

    /** True once the side-menu look has really been read (until then [menuStyle] is only a placeholder). */
    val menuStyleLoaded: StateFlow<Boolean> = combine(
        layoutPrefs.modernSidebarEnabled,
        layoutPrefs.modernSidebarBlurEnabled
    ) { _, _ -> true }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /**
     * True once the saved settings have really been read. A separate flag, not a check on [settings]
     * itself: when every Live TV setting is still at its default, the saved settings equal the
     * placeholder, so [settings] never changes and the guide would wait forever (a black page).
     * Set on the same read that fills [settings], so the two always arrive together.
     */
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded

    val settings: StateFlow<LiveTvSettings> = prefs.settings
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())

    val userState: StateFlow<LiveUserState> = prefs.userState
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveUserState())

    /** Picture shape per channel (see [com.nuvio.tv.livetv.player.PictureShape]). */
    val pictureShapes: StateFlow<Map<String, String>> = prefs.pictureShapes
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val status: StateFlow<LiveTvStatus> = repository.status
    val playbackState: StateFlow<LivePlaybackState> = playback.state

    internal val _now = MutableStateFlow(System.currentTimeMillis())
    val now: StateFlow<Long> = _now

    internal val searchQuery = MutableStateFlow("")
    /** Channels with a show matching the guide search (on now or in the next day), found in the stored guide. */
    internal val searchShowKeys = MutableStateFlow<Set<String>>(emptySet())
    internal var searchShowsJob: kotlinx.coroutines.Job? = null
    internal val searchShowsPending = MutableStateFlow(false)

    /**
     * Guide Time Offset: each channel's listings as last moved, by the original list. Declared
     * before [programs], whose first run can start while the rest is still being set up.
     */
    private val shiftedLists = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>()
    private var shiftedBy = 0L

    /** Programs with the user's EPG time offset applied. */
    val programs: StateFlow<Map<String, List<EpgProgram>>> = combine(
        repository.programs,
        settings.map { it.epgOffsetMinutes }.distinctUntilChanged(),
        // Copy spots and which of them have a guide of their own (see ChannelPlacement).
        userState.map { u ->
            val spots = (u.channelCopies.values.flatten() + u.customGroups.flatMap { it.channelKeys })
                .filterTo(HashSet()) { com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it) }
            val ownGuide = u.epgOverrides.keys.filterTo(HashSet()) { com.nuvio.tv.livetv.model.ChannelPlacement.isPlacement(it) }
            spots to ownGuide
        }.distinctUntilChanged()
    ) { map, offset, spots ->
        val shifted = if (offset == 0) { shiftedLists.clear(); map } else {
            val shift = offset * 60_000L
            if (shift != shiftedBy) { shiftedLists.clear(); shiftedBy = shift }
            // Only channels whose listings changed are moved again: each update of the guide
            // (as the hours pass, scrolling ahead) used to copy every show of every channel, and
            // made every guide row redraw. Keyed by the list itself (same list = same listings).
            val next = java.util.IdentityHashMap<List<EpgProgram>, List<EpgProgram>>(map.size)
            val out = map.mapValues { (_, list) ->
                val moved = next[list] ?: shiftedLists[list] ?: list.map { it.copy(startMs = it.startMs + shift, stopMs = it.stopMs + shift) }
                next[list] = moved
                moved
            }
            shiftedLists.clear()
            shiftedLists.putAll(next)
            out
        }
        // A copy spot without a guide of its own shows the original's listings, under its
        // own tag, so every row can look its shows up by the tag it carries.
        if (spots.first.isEmpty()) shifted else {
            var out: HashMap<String, List<EpgProgram>>? = null
            for (spot in spots.first) {
                if (spot in spots.second || spot in shifted) continue
                val list = shifted[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(spot)] ?: continue
                if (out == null) out = HashMap(shifted)
                out[spot] = list
            }
            out ?: shifted
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val eventChannels = repository.guideChannels.map(::GuideEventChannels)
        .flowOn(BackgroundWork.channelIndexing).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)

    private val channelNameSchedules = combine(
        eventChannels.map { it.slots }.distinctUntilChanged(),
        sportsRepository.known,
        sportsRepository.matches,
        prefs.playlists.map { list -> list.associate { it.id to it.lastUpdatedMs } }.distinctUntilChanged(),
        now,
    ) { slots, events, matches, updated, time ->
        EventGuidePrograms.infer(slots, events, matches, updated, time)
    }.distinctUntilChanged()

    private val guideListings = combine(
        programs,
        channelNameSchedules,
        userState.map { it.epgOverrides.keys }.distinctUntilChanged(),
    ) { listings, inferred, assigned ->
        listings to EventGuidePrograms.merge(listings, inferred, assigned)
    }

    private val hasSources: StateFlow<Boolean> =
        combine(prefs.playlists, com.nuvio.tv.livetv.lists.ListChannels.liveChannelsFlow) { playlists, lists ->
            playlists.any { !it.sportsOnly } || lists.isNotEmpty() // A Sports-only playlist has no guide
        }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /**
     * Channels with the user's renames and renumbering applied. Worked out once for the whole
     * app (guide, full screen and search share it) instead of once per screen.
     */
    val displayChannels: StateFlow<List<LiveChannel>> = channelStore.displayChannels
    internal val activeProfileId get() = prefs.activeProfileId

    /** Resolve just the returning channel, with the same visibility rules as the pane picker. */
    internal suspend fun awaitMultiviewPlaylistChannel(profileId: Int, channelKey: String): LiveChannel? =
        combine(activeProfileId, prefs.activeProfileReady, displayChannels, prefs.userState, prefs.settings) {
                profile, ready, channels, user, settings ->
            profile to if (ready && profile == profileId) {
                channelStore.displayedChannel(channelKey, channels)?.takeIf {
                    liveTvChannelVisibility(listOf(it), user, settings).visible.isNotEmpty()
                }
            } else null
        }.first { (profile, channel) -> profile != profileId || channel != null }.second

    internal fun mayResumeMultiviewPlaylistChannel(profileId: Int, channel: LiveChannel): Boolean =
        prefs.activeProfileReady.value && activeProfileId.value == profileId &&
            channelStore.displayedChannel(channel.key) == channel &&
            liveTvChannelVisibility(listOf(channel), userState.value, settings.value).visible.isNotEmpty()

    internal val guideFilterSession = session.guideFilters
    internal val guideFilters = guideFilterSession.selection
    internal val guideFilterCoverage = guideFilterSession.coverage

    private val englishGuideSelected = guideFilters.map { it.language == "en" }.distinctUntilChanged()

    // The shared channel list also drives the Channels tab and the full-screen overlay.
    // Keep only a set of hidden event keys, independent of which tab is composed.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun eventVisibility(names: Map<String, EventName>): kotlinx.coroutines.flow.Flow<Set<String>?> {
        if (!com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) return flowOf(null)
        return combine(
            repository.guideGeneration, prefs.activeProfileId,
            settings.map { it.epgOffsetMinutes }.distinctUntilChanged(),
            com.nuvio.tv.livetv.data.PlaybackMemory.destination,
            now.map { it / 60_000L }.distinctUntilChanged()
        ) { _, _, _, destination, _ -> destination }.flatMapLatest { destination ->
            if (destination != com.nuvio.tv.livetv.data.PlaybackMemory.Destination.GUIDE) flowOf<Set<String>?>(null)
            else kotlinx.coroutines.flow.flow<Set<String>?> {
                val candidates = names.asSequence().filter { it.value != EventName.READABLE }.map { it.key }
                emit(repository.hiddenEventChannels(candidates) { key, rows ->
                    val name = names.getValue(key)
                    val requiresTitle = name == EventName.NON_ENGLISH || rows.any { it.preferredEnglishEventTitle() == null }
                    requiresTitle && rows.none { row ->
                        row.preferredEnglishEventTitle()?.let { !com.nuvio.tv.livetv.data.isExplicitGuidePlaceholder(it) } == true
                    }
                })
            }
        }.distinctUntilChanged()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    internal val guidePresentation = englishGuideSelected.flatMapLatest { english ->
        if (english) {
            eventChannels.map { it.eventNames() }.distinctUntilChanged().flatMapLatest { names ->
                combine(guideListings, eventVisibility(names).onStart { emit(null) }) { (listings, inferred), hidden ->
                    englishEventGuide(names, listings, inferred, hidden)
                }
            }
        } else {
            guideListings.map { (_, inferred) -> GuidePresentation(programOverrides = inferred) }
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), GuidePresentation())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val hiddenEventKeys = englishGuideSelected.flatMapLatest { english ->
        if (english) guidePresentation.map { it.hiddenEventKeys }.distinctUntilChanged() else flowOf(emptySet())
    }

    // Custom group listing filters contributed by ghbarker (2026) for Nuvio + IPTV.
    // https://github.com/homelessbrian/NuvioPlusIPTV/pull/382
    private class FilteredGuideChannels(
        val shown: List<LiveChannel>,
        val all: List<LiveChannel> = shown,
        val placements: Map<String, Boolean> = emptyMap(),
    )

    private val guideFilteredChannels = combine(
        displayChannels, repository.guideChannels,
        combine(guideFilters, userState.map { it.epgOverrides.keys }.distinctUntilChanged()) { filters, overrides ->
            filters to overrides
        },
        guideFilterCoverage.map { it.result }.distinctUntilChanged(), hiddenEventKeys
    ) { shown, original, (filter, overrides), coverage, hiddenEvents ->
        if (!filter.active) FilteredGuideChannels(shown) else {
            val listings = coverage?.forChannels(original)
            val assignedSpots = if (listings != null && filter.listings != GuideListings.ALL) {
                overrides.filter(ChannelPlacement::isPlacement).groupBy(ChannelPlacement::baseKeyOf)
            } else emptyMap()
            val placements = HashMap<String, Boolean>()
            val allowed = original.asSequence().filter { channel ->
                val languageMatches = (filter.language != "en" || channel.key !in hiddenEvents) &&
                    filter.matchesLanguage(channel.name, channel.group, channel.guideLanguage)
                assignedSpots[channel.key]?.forEach { spot ->
                    placements[spot] = languageMatches && listings.allowsChannel(spot, filter.listings)
                }
                languageMatches && listings.allowsChannel(channel.key, filter.listings)
            }.mapTo(HashSet()) { it.key }
            FilteredGuideChannels(shown.filter { it.key in allowed }, shown, placements)
        }
    }.flowOn(Dispatchers.Default)

    private val stationIndex = combine(repository.guideChannels, prefs.playlists.map { list -> list.filterNot { it.sportsOnly }.map { it.id } }.distinctUntilChanged(),
        prefs.settings.distinctUntilChanged { a, b -> a.groupDuplicateChannels == b.groupDuplicateChannels &&
            a.backupGroupBy == b.backupGroupBy && a.backupSourceOrder == b.backupSourceOrder &&
            a.backupQualityOrder == b.backupQualityOrder && a.backupGroupOrder == b.backupGroupOrder }
    ) { channels, sources, options ->
        channels.size to if (options.groupDuplicateChannels) {
            GuideStations.build(channels, options, sources, GuideStationCache.fileIn(recorder.appContext.cacheDir))
        } else null
    }.flowOn(BackgroundWork.channelIndexing)
        // uiState already collects this for the ViewModel's lifetime. Start matching alongside
        // the other Guide inputs, without queuing older catalogues while the UI attaches.
        .buffer(0).shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)

    private val guideLists = combine(
        guideFilteredChannels,
        // Only what the lists use: saving the last channel, its picture quality or audio track
        // (on every channel change) used to rebuild every list over every channel, right when a
        // slower box needed its processor to start the new channel.
        combine(prefs.userState.distinctUntilChanged { a, b -> sameForLists(a, b) }, session.heldRecent) { user, held ->
            if (held != null) user.copy(recent = held) else user
        },
        combine(prefs.settings, com.nuvio.tv.livetv.model.PlaylistGroupOrder.changes) { settings, _ -> settings },
        com.nuvio.tv.livetv.parental.ParentalControls.unlocked,
        stationIndex,
    ) { channels, user, s, _, index ->
        val (indexedSize, stations) = index
        // The display and station flows observe the same catalog independently. Do not sort
        // all channels against the previous empty index while the real grouping is in flight.
        if (s.groupDuplicateChannels && channels.all.isNotEmpty() &&
            (stations == null || indexedSize != channels.all.size)) return@combine null
        withContext(BackgroundWork.channelIndexing) {
            prepareGuideLists(
                channels.shown, user, s, stations.takeIf { s.groupDuplicateChannels }, context = recorder.appContext,
                placementSources = channels.all, placementCoverage = channels.placements,
            ) to channels.all.isNotEmpty()
        }
    }.filterNotNull()

    private val builtUiState = combine(
        guideLists,
        session.currentGroupId,
        combine(searchQuery, searchShowKeys, searchShowsPending) { q, keys, pending -> Triple(q, keys, pending) },
        hasSources,
    ) { (lists, fromCatalog), groupIdRaw, search, hasSrc ->
        val built = lists.select(groupIdRaw, search.first, hasSrc, exactGroup = false, showKeys = search.second)
        BuiltGuide(if (search.third) built.copy(searchingShows = true) else built, fromCatalog, groupIdRaw)
    }.flowOn(Dispatchers.Default)

    /**
     * Soft launch (see [com.nuvio.tv.livetv.data.LiveTvSoftLaunch]): the list as it was last shown, read from the device on a
     * cold start, shown until the real list is built from the playlist (which then replaces it, never to come back).
     */
    private class BuiltGuide(val ui: LiveTvUiState, val fromCatalog: Boolean, val requestedGroup: String?)
    private class OpeningRows(val profile: Int, val ui: LiveTvUiState)
    private val softLaunch = MutableStateFlow<OpeningRows?>(null)
    @Volatile private var softRetired = false

    val uiState: StateFlow<LiveTvUiState> = combine(
        builtUiState.map<BuiltGuide, BuiltGuide?> { it }.onStart { emit(null) },
        combine(softLaunch, activeProfileId, prefs.activeProfileReady) { rows, profile, ready ->
            rows?.ui?.takeIf { ready && rows.profile == profile }
        },
        repository.status.map { it.loadedOnce }.distinctUntilChanged(),
    ) { built, soft, loadedOnce ->
        // A loaded channel file is not a usable Guide yet. Keep the opening rows
        // until the matching, filtering and sorting of that same list finishes.
        // Restoring the playing group can run after the saved rows were displayed.
        // Switch group and rows together, never via the empty pre-catalogue state.
        if (!softRetired && built != null && retireGuideSnapshot(built.fromCatalog, built.ui.hasSources,
                loadedOnce, repository.guideChannels.value.isNotEmpty(), built.requestedGroup == session.currentGroupId.value)) {
            softRetired = true
            softLaunch.value = null
        }
        if (soft != null && !softRetired) soft else built?.ui ?: LiveTvUiState()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvUiState())

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun startSoftLaunch() {
        // The local preload can finish reading the file before navigation reaches this screen.
        // A refresh may also be in flight on the first visit from Home.
        viewModelScope.launch {
            prefs.activeProfileReady.first { it }
            val status = repository.status.value
            if (softRetired || (status.loadedOnce && !status.loading)) return@launch
            val profile = activeProfileId.value
            val file = repository.softLaunchFile() ?: return@launch
            val snap = withContext(Dispatchers.IO) {
                val key = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.playlistsKey(prefs.playlists.first().filter { it.liveEnabled && !it.sportsOnly }.map { it.id })
                val saved = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.read(file, key, repository::indexedSavedGroup)
                    ?: return@withContext null
                val user = prefs.userState.first()
                val options = prefs.currentSettings()
                saved.takeIf { options.parentalPin.isEmpty() && it.selectedGroupId !in user.hiddenGroups &&
                    liveTvChannelVisibility(it.channels, user, options).visible.size == it.channels.size }
            } ?: return@launch
            if (softRetired || !prefs.activeProfileReady.value || activeProfileId.value != profile ||
                session.currentGroupId.value?.let { it != snap.selectedGroupId } == true) return@launch
            softLaunch.value = OpeningRows(profile, LiveTvUiState(
                groups = snap.groups, selectedGroupId = snap.selectedGroupId, channels = snap.channels,
                hasSources = true, orderableGroupIds = snap.orderableGroupIds, defaultGroupId = snap.defaultGroupId,
            ))
            if (snap.usedIndex) com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide opening group read from the saved channel index")
        }
        // Write: once the real list has settled (a few seconds without change), only when what is shown changed, and only
        // for the group Live TV opens on, so the next start shows what it will open on. Never while a search is shown or a
        // locked group is unlocked (the snapshot is the list as anyone would see it before the PIN).
        viewModelScope.launch {
            var lastSig = 0
            uiState.debounce(SOFT_LAUNCH_SAVE_DELAY_MS).collect { ui ->
                if (!softRetired || !ui.hasSources || ui.groups.isEmpty() || ui.channels.isEmpty()) return@collect
                if (ui.searchQuery.isNotBlank() || ui.selectedGroupId == ChannelGroup.SEARCH) return@collect
                if (com.nuvio.tv.livetv.parental.ParentalControls.unlocked.value.isNotEmpty()) return@collect
                if (ui.groups.any { it.id == ui.selectedGroupId && it.locked }) return@collect
                if (settings.value.openGroup != OpenGroup.LAST && ui.selectedGroupId != openingGroupId(ui)) return@collect
                val shown = ui.channels.take(com.nuvio.tv.livetv.data.LiveTvSoftLaunch.MAX_CHANNELS)
                val sig = withContext(Dispatchers.Default) {
                    var h = ui.selectedGroupId.hashCode()
                    ui.groups.forEach { g -> h = 31 * h + g.hashCode() }
                    shown.forEach { c -> h = 31 * h + c.hashCode() }
                    31 * h + ui.orderableGroupIds.hashCode()
                }
                if (sig == lastSig) return@collect
                lastSig = sig
                withContext(Dispatchers.IO) {
                    val file = repository.softLaunchFile() ?: return@withContext
                    val key = com.nuvio.tv.livetv.data.LiveTvSoftLaunch.playlistsKey(prefs.playlists.first().filter { it.liveEnabled && !it.sportsOnly }.map { it.id })
                    // All Channels and Favorites can also use the index for rows from their main playlist group.
                    val group = shown.groupingBy { it.groupId }.eachCount().maxByOrNull { it.value }?.key
                    com.nuvio.tv.livetv.data.LiveTvSoftLaunch.write(
                        file, key,
                        com.nuvio.tv.livetv.data.LiveTvSoftLaunch.Snapshot(ui.groups, ui.selectedGroupId, ui.defaultGroupId, ui.orderableGroupIds, shown),
                        group?.let { repository.indexedSavedGroup(it) },
                    )
                }
            }
        }
    }

    // After uiState above: an init block runs in the order it is written, and this one needs uiState.
    init { startSoftLaunch() }

    /** A channel that won't play: another channel by the same name, if there is one. */
    override fun onLiveFailure(channelKey: String, canTry: (LiveChannel) -> Boolean): Boolean = switchToBackup(channelKey, canTry)

    /** A replay that stopped: start it again from where it got to. */
    override fun onCatchupStalled(): Boolean {
        val s = _catchup.value
        val pos = catchupPositionMs()
        return if (s == null || pos == null) false else {
            val absolute = s.program.startMs + pos
            // Caught up with what the provider has (a replay is asked for up to just before the
            // moment it was started): nothing newer to ask for, so carry on live.
            if (s.recordingId == null && System.currentTimeMillis() - absolute < 60_000L) {
                backToLive(s.channel)
                return true
            }
            val at = programs.value[s.channel.key].orEmpty().firstOrNull { absolute >= it.startMs && absolute < it.stopMs } ?: s.program
            playCatchup(s.channel, at, absolute - at.startMs)
        }
    }

    init {
        // Gone to another group: Recently Watched shows its real order next time.
        viewModelScope.launch {
            session.currentGroupId.collect { if (it != ChannelGroup.RECENT) session.heldRecent.value = null }
        }
        // The player's settings, audio memory and catch-up notes are kept by [hooks] for the
        // whole app; this screen only answers backup switches and stalled replays while open.
        hooks.register(this)
        // Opening Live TV can outrun the application preload. Give the saved rows the
        // same head start on small boxes in either order. Empty installs refresh immediately.
        repository.ensureLoaded(updateCheckDelayMs = if (com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) 20_000 else 0)
        // Coming back to Live TV after hours in the background: anything due is updated now.
        repository.refreshIfStale()
        viewModelScope.launch {
            while (true) {
                // Nothing to keep up to date while a movie or episode plays in Nuvio's player.
                com.nuvio.tv.livetv.data.BackgroundWork.awaitOnDemandIdle()
                _now.value = System.currentTimeMillis()
                if (guideIsPartial.value && com.nuvio.tv.livetv.data.PlaybackMemory.destination.value !=
                    com.nuvio.tv.livetv.data.PlaybackMemory.Destination.GUIDE) {
                    delay(30_000)
                    continue
                }
                // Keep the hours around now loaded from the guide database as time passes.
                if (com.nuvio.tv.livetv.data.BackgroundWork.liveHold.value || com.nuvio.tv.livetv.data.BackgroundWork.nuvioPlaying.value) {
                    // A long full-screen session still needs the playing channel's now/next,
                    // without restarting all-channel browsing work alongside the video.
                    playback.playingChannel?.key?.let { repository.loadChannelsNow(listOf(it)) }
                    // Quick Channels, Up/Down browsing and the Multiview picker show what's on now
                    // on other channels too, and only now/next is kept for them: once the app has
                    // settled (not while the first channel starts), refill the pairs that ran out.
                    // Only channels whose show has ended are read, a few at a time.
                    if (android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime() > 60_000L) {
                        if (!guideIsPartial.value) repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                        repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                    }
                } else {
                    if (!guideIsPartial.value) repository.loadChannelsNow(uiState.value.channels.take(32).map { it.key })
                    repository.ensureRange(_now.value - 3 * 3_600_000L, _now.value + 12 * 3_600_000L)
                }
                delay(30_000)
            }
        }
        viewModelScope.launch {
            // Folded playlists in the group list stay folded between visits.
            if (!session.collapsedLoaded) {
                session.collapsedLoaded = true
                val saved = prefs.collapsedPlaylists()
                if (saved.isNotEmpty()) session.collapsedPlaylists.value = session.collapsedPlaylists.value + saved
            }
        }
        viewModelScope.launch {
            // Restore the remembered group once the user state is known.
            val remembered = prefs.userState.first()
            if (session.currentGroupId.value == null) {
                val s = prefs.currentSettings()
                session.currentGroupId.value = when (s.openGroup) {
                    OpenGroup.LAST -> remembered.lastGroupId
                    OpenGroup.FAVORITES -> ChannelGroup.FAVORITES
                    OpenGroup.DEFAULT -> null
                }
            }
        }
    }

    /** The group the guide was showing before a search, for Back from the results. */
    internal var searchReturnGroup: String? = null

    internal val automaticStationChecks = sportsRepository.settings.map { it.autoCheckChannels }.distinctUntilChanged()

    internal var guideProbe: com.nuvio.tv.livetv.sports.SportsProbeHost? = null
    internal var guideProbeOwner: Any? = null

    /** Playlists as they are now, for naming groups in the gear panel's Quick Channels page. */
    internal val playlistList: StateFlow<List<com.nuvio.tv.livetv.model.PlaylistSource>> = prefs.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The catch-up program playing, and where in it the current stream starts. */
    data class CatchupSession(
        val channel: LiveChannel,
        val program: EpgProgram,
        val baseOffsetMs: Long,
        /** A recording from Recordings playing as its own show (the "program" is the recording). */
        val recordingId: String? = null,
        /** That recording's poster as Recordings showed it (null: looked up here). */
        val recordingPoster: String? = null
    )

    internal var recordingSavedAt = 0L

    /** The next episode in a recording's folder, offered when the recording ends. */
    data class RecordingUpNext(val recordingId: String, val title: String, val episode: String)
    /** A recording played to its end: what comes next in its folder (null: none, so it closes). */
    data class RecordingEnd(val recordingId: String, val next: RecordingUpNext?)

    internal val _recordingEnded = MutableStateFlow<RecordingEnd?>(null)
    val recordingEnded: StateFlow<RecordingEnd?> = _recordingEnded

    internal val _catchup = MutableStateFlow<CatchupSession?>(null)
    val catchup: StateFlow<CatchupSession?> = _catchup
    init {
        viewModelScope.launch {
            _catchup.map { it?.takeIf { session -> session.recordingId == null }?.channel?.key }
                .distinctUntilChanged().collect { if (it == null) repository.releaseCatchupViewport() }
        }
    }

    /** Playlist id -> the kind of catch-up link that last worked there (this session only, shared by every screen). */
    internal val catchupForms: java.util.concurrent.ConcurrentHashMap<String, String> get() = hooks.catchupForms

    /** Playlist id -> the catch-up format picked in its settings ("" = Automatic). */
    internal val playlistCatchupFormat: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupFormat } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> when HLS catch-up last failed there (see [PlaylistSource.catchupNoHlsSince]). */
    internal val playlistNoHls: StateFlow<Map<String, Long>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupNoHlsSince } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> its catch-up time shift, in minutes. */
    internal val playlistCatchupShifts: StateFlow<Map<String, Int>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupShiftMinutes } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the time zone catch-up links are written in (picked in settings, else the server's). */
    internal val playlistZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupZone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlist id -> the catch-up time zone picked in its settings ("" = Automatic). */
    internal val playlistPickedZones: StateFlow<Map<String, String>> = prefs.playlists
        .map { l -> l.associate { it.id to it.catchupTimezone } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val epgSources: StateFlow<List<com.nuvio.tv.livetv.model.EpgSourceChannels>> = repository.epgSources
    /** Assign EPG's channel lists are being read (only when they weren't saved). */
    val epgListsLoading: StateFlow<Boolean> = repository.epgListsLoading
    /** One card in the home screen row: the channel, what's on now and what's next. */
    data class HomeRowEntry(val channel: LiveChannel, val now: EpgProgram?, val next: EpgProgram?)

    /**
     * The channels the home screen row shows (Favorites, Recently watched or one of your own
     * groups), loaded first at start-up so the row fills in straight away.
     */
    private val homeRowKeys: kotlinx.coroutines.flow.Flow<List<String>> =
        combine(displayChannels, userState, settings) { channels, user, s ->
            if (!s.homeRowEnabled || channels.isEmpty()) emptyList()
            else {
                val groupId = when (s.homeRowSource) {
                    "favorites", "" -> ChannelGroup.FAVORITES
                    "recent" -> ChannelGroup.RECENT
                    else -> s.homeRowSource
                }
                // Every channel in the group (no limit setting any more), up to a sane maximum.
                val limit = 200
                buildUi(channels, user, s, groupId, "", true, exactGroup = true, context = recorder.appContext).channels.take(limit).map { it.key }
            }
        }.flowOn(Dispatchers.Default).distinctUntilChanged()

    init {
        viewModelScope.launch {
            combine(
                // Only the first 40 are used: don't list every channel of a huge playlist.
                uiState.map { it.channels.take(40).map { c -> c.key } }.distinctUntilChanged(),
                userState.map { it.favorites }.distinctUntilChanged(),
                homeRowKeys
            ) { a, b, c -> c + b + a }
                .distinctUntilChanged()
                .flowOn(Dispatchers.Default)
                .collectLatest { keys ->
                    delay(1_500)
                    if (keys.isNotEmpty()) repository.rememberPriority(keys)
                }
        }
        // The group you open: its listings straight away, if they aren't loaded yet.
        viewModelScope.launch {
            uiState.map { it.channels.take(40).map { c -> c.key } }.distinctUntilChanged()
                .flowOn(Dispatchers.Default).collect { keys ->
                if (!guideIsPartial.value) repository.loadChannelsNow(keys)
            }
        }
    }

    init {
        // Posters for what's on now in the group on screen, fetched quietly one at a time in the
        // background, so they're already there as you move through the guide.
        viewModelScope.launch {
            uiState.map { it.channels.take(40) }.distinctUntilChanged().collectLatest { channels ->
                delay(2_000)
                if (!settings.value.showPosters) return@collectLatest
                for (ch in channels) {
                    // Never while the video is full screen: that's when it needs the box most.
                    LiveTvFullscreen.active.first { !it }
                    com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
                    val nowMs = System.currentTimeMillis()
                    val p = programs.value[ch.key]?.firstOrNull { nowMs >= it.startMs && nowMs < it.stopMs }
                    if (com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, p)) {
                        runCatching { channelPoster(ch, p, urgent = false) }
                        continue
                    }
                    if (p == null || com.nuvio.tv.livetv.data.LiveTvRepository.isPlaceholderTitle(p.title)) continue
                    runCatching { posterFor(p.title, p, ch, urgent = false) }
                }
            }
        }
    }

    /** Changes when the guide's days ahead need asking for again (see the repository). */
    val guideGeneration: StateFlow<Int> = repository.guideGeneration

    val epgAutoMatches: StateFlow<Map<String, com.nuvio.tv.livetv.model.EpgAssignment>> = repository.autoMatches

    /** Assign EPG changes waiting to be applied (all at once, when the panel closes). */
    @Volatile internal var epgChangesPending = false

    /** What changed in Assign EPG since the last commit: channel key -> new guide (null = automatic). */
    internal val pendingEpg = HashMap<String, com.nuvio.tv.livetv.model.EpgAssignment?>()

    internal var epgCommitJob: kotlinx.coroutines.Job? = null

    override fun onCleared() {
        hooks.unregister(this)
        commitEpgChanges()
        super.onCleared()
    }

    internal val detailCache = GuideDetailsCache(repository::programDetails)

    /** Playlist id -> name, for the playlist headings in the group list. */
    val playlistNames: StateFlow<Map<String, String>> = prefs.playlists
        .map { list -> list.filterNot { it.sportsOnly }.associate { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Add-on channel lists (id → whether guide matching by name is on), for their heading's menu. */
    val addonPlaylists: StateFlow<Map<String, Boolean>> = prefs.playlists
        .map { list -> list.filter { it.isAddon }.associate { it.id to it.guideNameMatch } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Playlists folded away in the group list (saved, so they stay folded next time). */
    val collapsedPlaylists = session.collapsedPlaylists

    val schedules = scheduler.schedules
    val seriesRules = scheduler.series

    /** Every recording (for the REC marks in the guide and the player). */
    val recordings = recorder.recordings

    /**
     * Starts recording the channel from now, stopping at [stopAtMs]; null records until it's
     * stopped by hand (with a safety stop after [UNTIL_STOPPED_MAX_MS], so a forgotten one can't
     * fill the drive). Storage preparation runs before the player lets go of its connection.
     */
    private val startingRecordings = HashSet<String>()

    fun startRecording(channel: LiveChannel, stopAtMs: Long?, onResult: (String) -> Unit) {
        resolveRecordingProgram(channel) { show -> startRecording(channel, stopAtMs, show, onResult) }
    }

    internal fun resolveRecordingProgram(channel: LiveChannel, ready: (EpgProgram?) -> Unit) {
        val cached = currentProgram(channel.key, System.currentTimeMillis())
        if (cached != null || !guideIsPartial.value) {
            ready(cached?.takeUnless { LiveTvRepository.isPlaceholderTitle(it.title) })
            return
        }
        val profile = activeProfileId.value
        viewModelScope.launch {
            while (profile == activeProfileId.value) {
                val offset = settings.value.epgOffsetMinutes
                val generation = guideGeneration.value
                val rows = repository.menuPrograms(channel.key, offset)
                if (profile != activeProfileId.value) return@launch
                if (generation != guideGeneration.value || offset != settings.value.epgOffsetMinutes) continue
                val at = System.currentTimeMillis()
                ready(rows.firstOrNull { it.startMs <= at && at < it.stopMs && !LiveTvRepository.isPlaceholderTitle(it.title) })
                return@launch
            }
        }
    }

    internal fun startRecording(channel: LiveChannel, stopAtMs: Long?, show: EpgProgram?, onResult: (String) -> Unit) {
        recorder.activeFor(channel.key)?.let { onResult(vmText(R.string.iptv_vm_already_recording)); return }
        if (!startingRecordings.add(channel.key)) { onResult(vmText(R.string.iptv_vm_rec_is_starting)); return }
        val now = System.currentTimeMillis()
        val guideOffsetMs = settings.value.epgOffsetMinutes * 60_000L
        val untilStopped = stopAtMs == null
        val stopAt = (stopAtMs ?: (now + UNTIL_STOPPED_MAX_MS)).coerceAtLeast(now + 60_000L)
        val title = show?.title?.let { titleMarks(it).title } ?: channel.name
        // Roughly 2 GB an hour in HD: say so if it may not fit (an hour's worth when it has no end).
        val needed = ((if (untilStopped) 60 * 60_000L else stopAt - now) / 3_600_000.0) * 2.0 * 1024 * 1024 * 1024
        onResult(vmText(R.string.iptv_vm_rec_starting, title))
        viewModelScope.launch {
            val request = coroutineContext.job
            var prepared: com.nuvio.tv.livetv.record.LiveTvRecorder.PreparedStorage? = null
            var handedOver = false
            try {
                val full = show?.withRecordingGuideDetails(guideOffsetMs) { repository.recordingProgramDetails(channel.key, it) }
                var freeBytes = Long.MAX_VALUE
                withContext(Dispatchers.IO) {
                    // Keep the preparation reference even if cancellation happens on dispatch back.
                    prepared = recorder.prepareStorage(title)
                    freeBytes = recorder.freeBytes()
                }
                val storage = checkNotNull(prepared)
                // The user may have changed channels while a sleeping USB drive woke up.
                val watching = storage.hasSpace && playback.playingChannel?.key == channel.key &&
                    playback.state.value.catchupTitle == null && recorder.activeFor(channel.key) == null
                val url = playback.liveUrlFor(channel)
                // Once the connection is handed over, finish committing it even if this screen
                // closes. Before that point, cancellation leaves live playback untouched.
                withContext(NonCancellable) {
                    if (watching) { playback.handOverForRecording(); handedOver = true }
                    val rec = withContext(Dispatchers.IO) {
                        recorder.start(
                            channel = channel, url = url, title = title,
                            episode = full?.episode, description = full?.description,
                            programStartMs = show?.startMs ?: 0L, programStopMs = show?.stopMs ?: 0L,
                            stopAtMs = stopAt, startDelayMs = if (watching) 1_500L else 0L,
                            preparedStorage = storage,
                        )
                    }
                    if (request.isActive && handedOver && playback.playingChannel?.key == channel.key && playback.state.value.catchupTitle == null) {
                        if (rec.isRecording) playback.playFromRecording(recorder.playlistFile(rec))
                        else playback.resumeAfterRecordingFailure()
                    }
                    val until = if (untilStopped) vmText(R.string.iptv_vm_until_you_stop) else formatClock(stopAt, settings.value.use24HourClock)
                    if (request.isActive) onResult(when {
                        !rec.isRecording -> plainProblem(recorder.appContext, rec.problem) ?: vmText(R.string.iptv_vm_rec_not_started)
                        freeBytes < needed -> vmText(R.string.iptv_vm_rec_until_low, title, until)
                        else -> vmText(R.string.iptv_vm_rec_until, title, until)
                    })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (request.isActive) {
                    if (handedOver && recorder.activeFor(channel.key) == null && playback.playingChannel?.key == channel.key) playback.resumeAfterRecordingFailure()
                    onResult(vmText(R.string.iptv_vm_rec_start_failed, title, plainError(recorder.appContext, failure, vmText(R.string.iptv_vm_storage_unavailable))))
                }
            } finally {
                startingRecordings.remove(channel.key)
                withContext(NonCancellable + Dispatchers.IO) { prepared?.let(recorder::discardPreparedStorage) }
            }
        }
    }

    fun currentProgram(channelKey: String, at: Long = _now.value): EpgProgram? =
        programs.value[channelKey]?.firstOrNull { at >= it.startMs && at < it.stopMs }
}

/** The most channels one Channel Row list shows (a huge group would otherwise mean thousands of tiles). */
internal const val ROW_LIST_MAX = 300

/** How far past the end of a show a catch-up replay keeps going (into the next shows). */
internal const val CONTINUE_MS = 3L * 60 * 60 * 1000

/** How long a replay waits for the server's time zone before playing without it. */
internal const val ZONE_WAIT_MS = 5_000L
/** Playlists already told this run that their server's time zone is unknown (one notice each). */
internal val zoneWarned: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

/** A TMDB 24/7 match as the show info the guide's panels already know how to show. */
internal fun com.nuvio.tv.livetv.data.LiveTv247Matcher.Match.toMeta() = com.nuvio.tv.domain.model.MetaPreview(
    id = "tmdb247:" + kind + ":" + title,
    type = when (kind) {
        "series" -> com.nuvio.tv.domain.model.ContentType.SERIES
        "movie", "collection" -> com.nuvio.tv.domain.model.ContentType.MOVIE
        else -> com.nuvio.tv.domain.model.ContentType.UNKNOWN
    },
    name = title,
    poster = poster,
    posterShape = com.nuvio.tv.domain.model.PosterShape.POSTER,
    background = backdrop,
    logo = null,
    description = overview,
    releaseInfo = year,
    imdbRating = rating,
    genres = emptyList()
)

/** How long catch-up sticks to TS on a provider whose HLS replays failed, before trying HLS again. */
internal const val HLS_RETRY_MS = 24L * 3_600_000L
