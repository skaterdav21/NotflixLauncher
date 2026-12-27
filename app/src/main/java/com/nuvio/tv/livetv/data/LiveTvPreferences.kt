package com.nuvio.tv.livetv.data

import kotlinx.coroutines.flow.retryWhen
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.nuvio.tv.livetv.model.ChannelPlacement
import com.nuvio.tv.livetv.model.matchFrameRate
import com.nuvio.tv.livetv.model.EpgSource
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.PlaylistSource
import com.nuvio.tv.livetv.sync.SetupSyncProjection
import com.nuvio.tv.livetv.sync.UsenetBackup
import com.nuvio.tv.livetv.record.NetworkFolderStore
import com.nuvio.tv.livetv.sync.DeviceSettingsBackup
import com.nuvio.tv.livetv.sync.LauncherDeviceBackup
import com.nuvio.tv.livetv.sync.PlaybackSettingsBackup
import com.nuvio.tv.livetv.sync.SyncPart
import com.nuvio.tv.livetv.sync.TvSharedSettingsSync
import com.nuvio.tv.livetv.sync.TvPreferenceSettingsSync
import com.nuvio.tv.livetv.sync.SyncParts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

@Singleton
class LiveTvPreferences @Inject internal constructor(
    @ApplicationContext internal val context: Context,
    internal val profileManager: com.nuvio.tv.core.profile.ProfileManager,
    internal val usenetBackup: UsenetBackup,
    private val playbackBackup: PlaybackSettingsBackup,
    private val sharedSettings: TvSharedSettingsSync,
    private val preferenceSettings: TvPreferenceSettingsSync,
    internal val sharingNative: com.nuvio.tv.settings.sharing.SharingNative,
) {
    // A provider edit/restore and publication of its staged imports are ordered together.
    // Unrelated playback/display preferences do not wait for a catalogue import.
    internal val sourceMutations = Mutex()

    // An Xtream response can arrive after an edit, removal or restore using the same id.
    // Hold the same lock as updatePlaylists/importFromSync only for local publication.
    internal suspend fun publishXtreamArchive(source: PlaylistSource, publish: () -> Unit): Boolean =
        sourceMutations.withLock {
            if (!source.isXtream || !source.liveEnabled || source !in currentPlaylists()) return@withLock false
            publish()
            true
        }

    suspend fun <T> withCurrentPlaylist(source: PlaylistSource, publish: () -> T): T = sourceMutations.withLock {
        val latest = currentPlaylists().firstOrNull { it.id == source.id }
        if (latest == null || !latest.isStalker || latest.stalkerConfig != source.stalkerConfig ||
            latest.enabled != source.enabled || latest.importLive != source.importLive ||
            latest.importVod != source.importVod || latest.useEmbeddedEpg != source.useEmbeddedEpg ||
            latest.guideShiftMinutes != source.guideShiftMinutes || latest.catchupShiftMinutes != source.catchupShiftMinutes
        ) throw com.nuvio.stalker.StalkerException(com.nuvio.stalker.StalkerError.STALE_SESSION)
        publish()
    }

    /** The stores and the background jobs started below run here; [close] stops them all (tests). */
    private val background = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** Stops the stores and background jobs and waits for them. The app's instance lives as long as the app; tests call this before deleting its folder. */
    internal suspend fun close() = background.coroutineContext.job.cancelAndJoin()

    internal val rawStore: DataStore<Preferences> = RetryingReads(PreferenceDataStoreFactory.create(
        scope = background,
        produceFile = { context.preferencesDataStoreFile("live_tv") }
    ))

    internal val store = com.nuvio.tv.settings.sharing.SharingLiveStore(rawStore,profileManager.activeProfileId)

    /**
     * Small, frequently written, this-TV-only data (quality badges, On Demand import times),
     * kept apart so saving it doesn't rewrite and re-read the main settings every time.
     */
    internal val deviceStore: DataStore<Preferences> = RetryingReads(PreferenceDataStoreFactory.create(
        scope = background,
        produceFile = { context.preferencesDataStoreFile("live_tv_device") }
    ))

    internal object Keys {
        val playlists = stringPreferencesKey("playlists")
        val epgs = stringPreferencesKey("epg_sources")
        val listChannels = stringPreferencesKey("list_channels") // Our own channel lists

        val showInSidebar = booleanPreferencesKey("show_in_sidebar")
        val showImportProgress = booleanPreferencesKey("show_import_progress")
        val showNames = booleanPreferencesKey("show_channel_names")
        val twoLineNames = booleanPreferencesKey("two_line_channel_names")
        val detailedRows = booleanPreferencesKey("detailed_guide_rows")
        val showNumbers = booleanPreferencesKey("show_channel_numbers")
        val markPlaying = booleanPreferencesKey("mark_playing_channel")
        val showLogos = booleanPreferencesKey("show_channel_logos")
        val showPreview = booleanPreferencesKey("show_preview")
        val keepLiveOnHome = booleanPreferencesKey("keep_live_on_home")
        val previewHomeChannels = booleanPreferencesKey("preview_home_channels")
        val muteHomePreview = booleanPreferencesKey("mute_home_preview")
        val homePreviewMinutes = intPreferencesKey("home_preview_minutes")
        val showDetails = booleanPreferencesKey("show_program_details")
        val showFavGroup = booleanPreferencesKey("show_favorites_group")
        val showRecentGroup = booleanPreferencesKey("show_recent_group")
        val compactRows = booleanPreferencesKey("compact_rows")
        val showProgramTimes = booleanPreferencesKey("show_program_times")
        val showEpisodeNumbers = booleanPreferencesKey("show_episode_numbers")
        val guideSize = stringPreferencesKey("guide_size")
        val epgOffset = intPreferencesKey("epg_offset_minutes")
        val reverseZap = booleanPreferencesKey("reverse_zap")
        val zapMode = stringPreferencesKey("zap_mode")
        val autoPlayLast = booleanPreferencesKey("auto_play_last")
        val rememberGroup = booleanPreferencesKey("remember_group")
        val openGroup = stringPreferencesKey("open_group")
        val fullscreenOnSelect = booleanPreferencesKey("fullscreen_on_select")
        val bannerSeconds = intPreferencesKey("banner_seconds")
        val playlistRefresh = intPreferencesKey("playlist_refresh_hours")
        val epgRefresh = intPreferencesKey("epg_refresh_hours")
        val epgPast = intPreferencesKey("epg_past_hours")
        val epgFuture = intPreferencesKey("epg_future_days")
        val clock24 = booleanPreferencesKey("clock_24h")
        val autoReconnect = booleanPreferencesKey("auto_reconnect")
        val autoBackupChannel = booleanPreferencesKey("auto_backup_channel")
        val hideStrayEntries = booleanPreferencesKey("hide_stray_entries")
        val catchupCache = booleanPreferencesKey("catchup_cache")
        val channelSort = stringPreferencesKey("channel_sort")
        val solidHighlight = booleanPreferencesKey("solid_highlight")
        val showInSearch = booleanPreferencesKey("show_in_search")
        val guideSearchLive = booleanPreferencesKey("guide_search_live")
        val guideSearchCatalog = booleanPreferencesKey("guide_search_catalog")
        val guideSearchOnDemand = booleanPreferencesKey("guide_search_ondemand")
        val vodSearchLive = booleanPreferencesKey("vod_search_live")
        val vodSearchCatalog = booleanPreferencesKey("vod_search_catalog")
        val vodSearchOnDemand = booleanPreferencesKey("vod_search_ondemand")
        val showAllGroup = booleanPreferencesKey("show_all_group")
        val resumeInPreview = booleanPreferencesKey("resume_in_preview")
        val showGroupCounts = booleanPreferencesKey("show_group_counts")
        val groupIcons = booleanPreferencesKey("group_icons")
        val openLiveTvTab = stringPreferencesKey("open_live_tv_tab")
        val groupsOnHoldLeft = booleanPreferencesKey("groups_on_hold_left")
        val smallHeader = booleanPreferencesKey("small_header")
        val aspectMode = stringPreferencesKey("aspect_mode")
        val groupDuplicateChannels = booleanPreferencesKey("group_duplicate_channels")
        val guideFilterLanguage = stringPreferencesKey("guide_filter_language")
        val guideFilterIncludeUnknown = booleanPreferencesKey("guide_filter_include_unknown")
        val guideFilterListings = stringPreferencesKey("guide_filter_listings")
        val sequentialNumbers = booleanPreferencesKey("sequential_numbers")
        val overlayMode = booleanPreferencesKey("overlay_mode")
        val overlayKeepOpen = booleanPreferencesKey("overlay_keep_open")
        val overlayShowDetails = booleanPreferencesKey("overlay_show_details")
        val startOnLiveTv = booleanPreferencesKey("start_on_live_tv")
        val startPage = stringPreferencesKey("start_page")
        val openOn = stringPreferencesKey("open_on")
        val launcherCardShape = stringPreferencesKey("launcher_card_shape")
        val logoSourcesOff = stringPreferencesKey("logo_sources_off")
        val catchupPreferHls = booleanPreferencesKey("catchup_prefer_hls")
        val catchupShift = intPreferencesKey("catchup_shift_minutes")
        val parentalPin = stringPreferencesKey("parental_pin")
        val lockAdultContent = booleanPreferencesKey("lock_adult_content")
        val lockLogins = booleanPreferencesKey("lock_logins")
        /** The network folder for recordings (JSON); "" once removed. Synced (Logins part) so other TVs and phones get it. */
        val networkFolder = stringPreferencesKey("network_folder")
        val showQualityBadges = booleanPreferencesKey("show_quality_badges")
        val showFrameRate = booleanPreferencesKey("show_frame_rate")
        val matchFrameRate = booleanPreferencesKey("match_frame_rate")
        val frameRateMode = stringPreferencesKey("frame_rate_mode")
        val matchResolution = booleanPreferencesKey("match_resolution")
        val onDemandInSidebar = booleanPreferencesKey("on_demand_in_sidebar")
        val onDemandEnabled = booleanPreferencesKey("on_demand_enabled")
        val recordingsInSidebar = booleanPreferencesKey("recordings_in_sidebar")
        val sideMenuOrder = stringPreferencesKey("side_menu_order")
        val sideMenuHidden = stringPreferencesKey("side_menu_hidden")
        val calendarInMenu = booleanPreferencesKey("calendar_in_menu")
        val sideMenuLine = booleanPreferencesKey("side_menu_line")
        val sideMenuNuTubeLine = booleanPreferencesKey("side_menu_nutube_line")
        val sideMenuFit = booleanPreferencesKey("side_menu_fit")
        val calendarUpcomingRow = booleanPreferencesKey("calendar_upcoming_row")
        val calendarNewEpisodeCards = booleanPreferencesKey("calendar_new_episode_cards")
        val calendarHideSpoilers = booleanPreferencesKey("calendar_hide_spoilers")
        val calendarCountry = stringPreferencesKey("calendar_country")
        val calendarSkipNewsTalk = booleanPreferencesKey("calendar_skip_news_talk")
        val calendarView = stringPreferencesKey("calendar_view")
        val calendarOkAction = stringPreferencesKey("calendar_ok_action")
        val calendarHideWatched = booleanPreferencesKey("calendar_hide_watched")
        val calendarSports = booleanPreferencesKey("calendar_sports")
        val calendarFollows = stringPreferencesKey("calendar_follows")
        val calendarHiddenShows = stringPreferencesKey("calendar_hidden_shows")
        /** Profiles kept matched ("1,3" per group): each group shares one copy of its Live TV choices. */
        val profileMatch = stringSetPreferencesKey("profile_match_groups")
        val calendarChannelPicks = stringPreferencesKey("calendar_channel_picks")
        /** "Fix match" picks for recordings and On Demand titles (JSON object), see TitleMatchFixes. */
        val titleMatchFixes = stringPreferencesKey("title_match_fixes")
        val recordingWatched = stringPreferencesKey("recording_watched")
        val calendarPlans = stringPreferencesKey("calendar_plans")
        val onDemandInStreams = booleanPreferencesKey("on_demand_in_streams")
        val onDemandStreamsPosition = stringPreferencesKey("on_demand_streams_position")
        val onDemandAutoPlay = booleanPreferencesKey("on_demand_auto_play")
        val onDemandPlayDirect = booleanPreferencesKey("on_demand_play_direct")
        val searchOrder = stringPreferencesKey("search_order")
        val searchPreview = booleanPreferencesKey("search_preview")
        val searchResultsView = stringPreferencesKey("search_results_view")
        val searchStartGuide = stringPreferencesKey("search_start_guide")
        val searchStartOnDemand = stringPreferencesKey("search_start_ondemand")
        val searchEverythingCatalog = stringPreferencesKey("search_everything_catalog")
        val onDemandAddonPosters = booleanPreferencesKey("on_demand_addon_posters")
        val groupPlaylistHeadings = booleanPreferencesKey("group_playlist_headings")
        /** This TV has had Group by Playlist turned on once (per TV, never synced). */
        val groupPlaylistTurnedOn = booleanPreferencesKey("group_playlist_turned_on_once")
        /** This TV has looked once for channels renamed before renames were followed (per TV). */
        val renamedChannelsChecked = booleanPreferencesKey("renamed_channels_checked")
        /** This TV only: ids of playlists and guides removed here, not yet passed on by sync. */
        val removedSources = stringSetPreferencesKey("removed_sources")
        val nameRemovals = stringPreferencesKey("name_removals")
        val cleanGroupNames = booleanPreferencesKey("clean_group_names")
        val cleanChannelNames = booleanPreferencesKey("clean_channel_names")
        val cleanVodGroupNames = booleanPreferencesKey("clean_vod_group_names")
        val developerTools = booleanPreferencesKey("developer_tools")
        val browseByChannelName = booleanPreferencesKey("browse_by_channel_name")
        val showPlaylistInInfo = booleanPreferencesKey("show_playlist_in_info")
        val showNowLine = booleanPreferencesKey("show_now_line")
        val modernInterface = booleanPreferencesKey("modern_interface")
        val modernMotion = stringPreferencesKey("modern_motion")
        val modernCardGradient = booleanPreferencesKey("modern_card_gradient")
        val modernFullBar = stringPreferencesKey("modern_full_bar")
        val modernFlags = booleanPreferencesKey("modern_flags")
        val modernSize = stringPreferencesKey("modern_size")
        val audioPassthrough = booleanPreferencesKey("audio_passthrough")
        val showPosters = booleanPreferencesKey("show_posters")
        val vodMergeDuplicates = booleanPreferencesKey("vod_merge_duplicates")
        val vodHideNonEnglish = booleanPreferencesKey("vod_hide_non_english")
        val homeRowPlaylistNames = booleanPreferencesKey("home_row_playlist_names")
        val vodDefaultSort = stringPreferencesKey("vod_default_sort")
        val recordingStorage = stringPreferencesKey("recording_storage")
        val recordingSpaceRule = stringPreferencesKey("recording_space_rule")
        val recordingKeepDays = intPreferencesKey("recording_keep_days")
        val showCommercialSkip = booleanPreferencesKey("show_commercial_skip")
        val detectCommercials = booleanPreferencesKey("detect_recording_commercials")
        val autoSkipCommercials = booleanPreferencesKey("auto_skip_commercials")
        val recordingOptimization = stringPreferencesKey("recording_optimization")
        val recordPre = intPreferencesKey("record_pre_minutes")
        val recordPost = intPreferencesKey("record_post_minutes")
        val vodSorts = stringPreferencesKey("vod_sorts")
        /** On Demand: the one playlist this profile shows there (none = every playlist). */
        val vodPlaylist = stringPreferencesKey("vod_playlist")
        /** On Demand: Tidy View on ("1") for this profile: Trending rows and Genres / Directors collections. */
        val vodTidy = stringPreferencesKey("vod_tidy")
        val homeRowEnabled = booleanPreferencesKey("home_row_enabled")
        val homeRowHiddenProfiles = stringSetPreferencesKey("home_row_hidden_profiles")
        val homeRowAboveContinueWatching = booleanPreferencesKey("home_row_above_cw")
        val homeRowSource = stringPreferencesKey("home_row_source")
        val homeRowTitle = stringPreferencesKey("home_row_title")
        val homeRowSort = stringPreferencesKey("home_row_sort")
        val homeRowLimit = intPreferencesKey("home_row_limit")
        val homeRowHidePlaceholders = booleanPreferencesKey("home_row_hide_placeholders")
        val homeRowOpensGuide = booleanPreferencesKey("home_row_opens_guide")
        val homeRowShowNext = booleanPreferencesKey("home_row_show_next")
        val homeRowCompact = booleanPreferencesKey("home_row_compact")
        val bufferSize = stringPreferencesKey("buffer_size")
        val adaptiveLiveBufferEnabled = booleanPreferencesKey("adaptive_live_buffer")
        val groupSort = stringPreferencesKey("group_sort")
        val timeshiftEnabled = booleanPreferencesKey("timeshift_enabled")
        val timeshiftMinutes = intPreferencesKey("timeshift_minutes")
        val rewindAlways = booleanPreferencesKey("rewind_always")
        val captionsByDefault = booleanPreferencesKey("captions_by_default")
        val subtitleSizePercent = intPreferencesKey("subtitle_size_percent")
        val subtitleVerticalOffsetPercent = intPreferencesKey("subtitle_vertical_offset_percent")
        val clockMode = stringPreferencesKey("clock_mode")
        val playlistAccounts = stringPreferencesKey("playlist_accounts")
        val clockPosition = stringPreferencesKey("clock_position")
        val clockSize = stringPreferencesKey("clock_size")
        val clockOpacity = intPreferencesKey("clock_opacity")
        val clockBackground = booleanPreferencesKey("clock_background")
        val panelBackground = stringPreferencesKey("panel_background")
        val guideInfoBackground = stringPreferencesKey("guide_info_background")
        val guideBackdrop = stringPreferencesKey("guide_backdrop")
        val recentInPanel = booleanPreferencesKey("recent_in_panel")
        val panelRow = stringPreferencesKey("panel_row")
        val panelRowLists = stringPreferencesKey("panel_row_lists")
        val panelRowLast = stringPreferencesKey("panel_row_last")
        val panelRowOpens = stringPreferencesKey("panel_row_opens")
        val backupGroupBy = stringPreferencesKey("backup_group_by")
        val backupSourceOrder = stringPreferencesKey("backup_source_order")
        val backupQualityOrder = stringPreferencesKey("backup_quality_order")
        val backupGroupOrder = stringPreferencesKey("backup_group_order")
        val simpleLiveTv = booleanPreferencesKey("simple_live_tv")
        val channelSurf = booleanPreferencesKey("channel_surf")
        val barHidden = stringPreferencesKey("bar_hidden")
        val guideInfoHidden = stringPreferencesKey("guide_info_hidden")
        val launcherRows = stringPreferencesKey("launcher_rows")
        val lockedGroups = stringSetPreferencesKey("locked_groups")
        val favoriteGroups = stringSetPreferencesKey("favorite_groups")
        // Favorites / your own groups you arranged by hand while Name or Number sort is on.
        val ownOrderLists = stringSetPreferencesKey("own_order_lists")
        val collapsedPlaylists = stringSetPreferencesKey("collapsed_playlists")
        val reminders = stringPreferencesKey("reminders")
        val channelQuality = stringPreferencesKey("channel_quality")
        val channelAudio = stringPreferencesKey("channel_audio")
        val channelCaptions = stringPreferencesKey("channel_captions")
        val vodHiddenCategories = stringSetPreferencesKey("vod_hidden_categories")
        /** On Demand Tidy View: parts switched off ("part:<id>") and genres / directors hidden (their folder ids). */
        val vodTidyHidden = stringSetPreferencesKey("vod_tidy_hidden")
        /** On Demand titles taken off Home's On Demand rows (their uids); they stay in On Demand. */
        val vodHiddenHome = stringSetPreferencesKey("vod_hidden_home")
        val vodGroupOrder = stringPreferencesKey("vod_group_order")
        val vodGroupNames = stringPreferencesKey("vod_group_names")
        val onDemandImports = stringPreferencesKey("on_demand_imports")
        val channelOrder = stringPreferencesKey("channel_order")
        val channelCopies = stringPreferencesKey("channel_copies")

        val hiddenChannels = stringSetPreferencesKey("hidden_channels")
        val hiddenGroups = stringSetPreferencesKey("hidden_groups")
        /** Playlists (their ids) a profile doesn't show; the playlists themselves stay shared. */
        val hiddenPlaylists = stringSetPreferencesKey("hidden_playlists")
        /** Launcher 1.2.5's per-profile playlists are on (see mergeProfilePlaylistsOnce), and done merging. */
        val sourcesPerProfile = booleanPreferencesKey("sources_per_profile")
        val profilePlaylistsMerged = booleanPreferencesKey("profile_playlists_merged")
        val favorites = stringPreferencesKey("favorites")
        val recent = stringPreferencesKey("recent")
        /** Recently watched channel -> the group it was opened from, as JSON. */
        val recentGroups = stringPreferencesKey("recent_groups")
        val lastChannel = stringPreferencesKey("last_channel")
        val previousChannel = stringPreferencesKey("previous_channel")
        val lastGroup = stringPreferencesKey("last_group")
        val channelNames = stringPreferencesKey("channel_names")
        val channelLogos = stringPreferencesKey("channel_logos")
        val channelNumbers = stringPreferencesKey("channel_numbers")
        val groupNames = stringPreferencesKey("group_names")
        val groupOrder = stringPreferencesKey("group_order")
        val customGroups = stringPreferencesKey("custom_groups")
        val epgOverrides = stringPreferencesKey("epg_overrides")
        /** Channel key → PictureShape name, for channels set away from Auto. */
        val pictureShapes = stringPreferencesKey("picture_shapes")
        /** Sports: settings and channel fixes (shared by every profile), as JSON. */
        val sports = stringPreferencesKey("sports")
        /**
         * Sports on or off (Settings → Sidebar), kept per profile like the other menu
         * choices. The shared Sports settings above still carry the first profile's choice, so
         * older versions and sync keep working; a profile with no copy here follows that one.
         */
        val sportsInSidebar = booleanPreferencesKey("sports_in_sidebar")
        /** Sports: the teams, leagues and names you follow, and game reminders (per profile), as JSON. */
        val sportsMine = stringPreferencesKey("sports_mine")
        /** Live TV and Sports rows added to Nuvio's home screen (per profile), as JSON. */
        val homeRows = stringPreferencesKey("home_live_rows")
    }

    // ---------- Nuvio profiles ----------
    // Favorites, recents, hidden and arranged groups/channels, reminders and On Demand's hidden
    // categories and order are kept per Nuvio profile. Playlists, guides, settings, renames,
    // channel numbers, EPG choices and parental locks stay shared by every profile.
    // The first profile uses the original keys (so nothing moves for it); the others use the same
    // names with "_p<id>" on the end, the same way Nuvio names its own per-profile files.

    internal val currentProfile: Int get() = profileManager.activeProfileId.value
    internal val activeProfileId get() = profileManager.activeProfileId
    internal val activeProfileReady get() = profileManager.activeProfileReady

    internal val personalStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.favorites, Keys.recent, Keys.recentGroups, Keys.lastChannel, Keys.previousChannel, Keys.lastGroup,
        Keys.groupOrder, Keys.customGroups, Keys.channelOrder, Keys.channelCopies, Keys.reminders,
        Keys.vodGroupOrder, Keys.vodSorts, Keys.vodPlaylist, Keys.vodTidy, Keys.sportsMine, Keys.homeRows
    )
    internal val personalSetKeys: List<Preferences.Key<Set<String>>> = listOf(
        Keys.hiddenChannels, Keys.hiddenGroups, Keys.vodHiddenCategories, Keys.favoriteGroups, Keys.ownOrderLists, Keys.hiddenPlaylists, Keys.vodTidyHidden,
        Keys.vodHiddenHome
    )

    /**
     * The Sidebar choices (Settings → Sidebar), kept per profile: which pages are
     * on, their order, the page the app opens on, and how the menu looks. The first profile keeps
     * the original keys; the others use "<key>_p<id>". Sports on/off is [Keys.sportsInSidebar].
     */
    internal val menuBoolKeys: List<Preferences.Key<Boolean>> = listOf(
        Keys.showInSidebar, Keys.onDemandEnabled, Keys.onDemandInSidebar, Keys.recordingsInSidebar,
        Keys.calendarInMenu, Keys.sideMenuLine, Keys.sideMenuNuTubeLine, Keys.sideMenuFit
    )
    internal val menuStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.sideMenuOrder, Keys.openOn, Keys.sideMenuHidden
    )

    /** Profile [id]'s own copy of [key], whatever it is matched with. */
    @JvmName("ownString")
    internal fun own(key: Preferences.Key<String>, id: Int): Preferences.Key<String> =
        if (id <= 1) key else stringPreferencesKey("${key.name}_p$id")

    @JvmName("ownSet")
    internal fun own(key: Preferences.Key<Set<String>>, id: Int): Preferences.Key<Set<String>> =
        if (id <= 1) key else stringSetPreferencesKey("${key.name}_p$id")

    @JvmName("ownBool")
    internal fun own(key: Preferences.Key<Boolean>, id: Int): Preferences.Key<Boolean> =
        if (id <= 1) key else booleanPreferencesKey("${key.name}_p$id")

    /** Groups of matched profiles. A profile in no group is its own owner. */
    internal class MatchGroups(val groups: List<Set<Int>>) {
        fun groupOf(id: Int): Set<Int>? = groups.firstOrNull { id in it }
        fun owner(id: Int): Int = groupOf(id)?.minOrNull() ?: id
    }

    internal val noMatches = MatchGroups(emptyList())
    internal var matchMemoRaw: Set<String>? = null
    @Volatile internal var matchMemo: MatchGroups = noMatches

    private val SEEDED = Regex("""^profile_seeded_p(\d+)$""")

    /** What "Copy Settings" carries from one profile to another (history and reminders stay). */
    internal val copiedStringKeys: List<Preferences.Key<String>> = listOf(
        Keys.favorites, Keys.groupOrder, Keys.customGroups, Keys.channelOrder, Keys.channelCopies,
        Keys.vodGroupOrder, Keys.vodSorts, Keys.vodPlaylist, Keys.vodTidy, Keys.sportsMine, Keys.homeRows
    )
    internal val copiedCalendarKeys: List<Preferences.Key<String>> = listOf(
        Keys.calendarFollows, Keys.calendarHiddenShows
    )

    /** The choices matched profiles share (one copy per group). */
    internal val matchedKeyNames: Set<String> =
        (copiedStringKeys + copiedCalendarKeys + menuStringKeys).map { it.name }.toSet() +
            personalSetKeys.map { it.name } +
            (menuBoolKeys + Keys.sportsInSidebar).map { it.name }

    /**
     * Profile [targetId] gets profile [sourceId]'s Live TV choices and home row, once. Watch history
     * and reminders are kept. Playlists, guides and settings are already shared by every profile.
     * A matched target changes its whole group's shared copy.
     */
    suspend fun copyProfileChoices(sourceId: Int, targetId: Int) {
        if (sourceId == targetId) return
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            if (g.owner(sourceId) == g.owner(targetId)) return@edit
            writeChoices(p, before, sourceId, g.owner(targetId))
            followHomeRow(p, sourceId, g.groupOf(targetId) ?: setOf(targetId))
        }
    }

    /** Groups of profiles kept matched (each set has two or more profiles). */
    val profileMatchGroups: Flow<List<Set<Int>>> = store.data
        .map { groupsOf(it).groups }
        .distinctUntilChanged()

    /**
     * [targetId] takes [sourceId]'s Live TV choices and stays matched with it (and with anyone
     * either was already matched with) from now on. The group keeps one copy of its choices;
     * the other members' old copies are removed. History and reminders stay each profile's own.
     */
    suspend fun matchProfiles(sourceId: Int, targetId: Int) {
        if (sourceId == targetId) return
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            val a = g.groupOf(sourceId) ?: setOf(sourceId)
            val b = g.groupOf(targetId) ?: setOf(targetId)
            val merged = a + b
            val owner = merged.min()
            writeChoices(p, before, sourceId, owner)
            (merged - owner).forEach { m ->
                (copiedStringKeys + copiedCalendarKeys + menuStringKeys).forEach { k -> p.remove(own(k, m)) }
                personalSetKeys.forEach { k -> p.remove(own(k, m)) }
                (menuBoolKeys + Keys.sportsInSidebar).forEach { k -> p.remove(own(k, m)) }
                if (m > 1) {
                    p[seededKey(m)] = true
                    p[menuSeededKey(m)] = true
                }
            }
            followHomeRow(p, sourceId, merged)
            p[Keys.profileMatch] = encodeMatch(g.groups.filterNot { it == a || it == b } + listOf(merged))
        }
    }

    /**
     * Profile [id] stops matching. With [keepCopy] it keeps a copy of the group's current choices
     * (nothing is lost); a deleted profile doesn't. The rest of the group stays matched.
     */
    suspend fun stopMatching(id: Int, keepCopy: Boolean = true) {
        store.edit { p ->
            val before = p.toPreferences()
            val g = groupsOf(before)
            val group = g.groupOf(id) ?: return@edit
            val owner = group.min()
            val rest = group - id
            if (rest.isNotEmpty()) {
                val newOwner = rest.min()
                if (newOwner != owner) writeChoices(p, before, owner, newOwner)
            }
            if (keepCopy && id != owner) writeChoices(p, before, owner, id)
            p[Keys.profileMatch] = encodeMatch(g.groups.filterNot { it == group } + listOf(rest))
        }
        // Not keeping a copy means the profile itself is going away: take its own copies out too.
        if (!keepCopy) forgetProfile(id)
    }

    init {
        // Read only when a report is copied or opened (after this object is fully set up).
        com.nuvio.tv.livetv.model.LiveTvLoadReport.settingsSource = {
            val profile = profileManager.activeProfile?.name?.takeIf { it.isNotBlank() }
                ?: "profile ${profileManager.activeProfileId.value}"
            com.nuvio.tv.livetv.model.LiveTvLoadReport.describeSettings(
                profile, playlists.first(), userState.first(), settings.first()
            )
        }
        background.launch {
            runCatching { turnOnPlaylistGroupsOnce() }
        }
        background.launch {
            runCatching { mergeProfilePlaylistsOnce() }
        }
        background.launch {
            profileManager.activeProfileId.collect { id -> runCatching { seedProfile(id) } }
        }
        // Keeps the matched-profiles list current (it also arrives with a cloud restore).
        background.launch {
            runCatching { store.data.collect { groupsOf(it) } }
        }
    }

    /**
     * Each screen that watches these lists, settings or user data used to decode them again on
     * every save (every channel change saves). One saved copy is now decoded once and every
     * screen gets the same result; an unchanged result is handed back as the same object, so
     * each screen's "did it change" check is instant.
     */
    private class SnapshotMemo<T> {
        private var a: Any? = null
        private var b: Any? = null
        private var id = Int.MIN_VALUE
        private var has = false
        private var value: T? = null

        @Suppress("UNCHECKED_CAST")
        @Synchronized
        fun get(a: Any, b: Any?, id: Int, compute: () -> T): T {
            if (has && a === this.a && b === this.b && id == this.id) return value as T
            val fresh = compute()
            val result = if (has && fresh == value) value as T else fresh
            this.a = a; this.b = b; this.id = id; value = result; has = true
            return result
        }
    }

    private val playlistsMemo = SnapshotMemo<List<PlaylistSource>>()
    private val epgsMemo = SnapshotMemo<List<EpgSource>>()
    private val settingsMemo = SnapshotMemo<LiveTvSettings>()
    private val userStateMemo = SnapshotMemo<LiveUserState>()

    /** The network folder for recordings as JSON: null when never set up here or synced, "" once removed. */
    val networkFolderJson: Flow<String?> = store.data.map { it[Keys.networkFolder] }.distinctUntilChanged()

    suspend fun setNetworkFolderJson(json: String) {
        store.edit { it[Keys.networkFolder] = json }
    }

    val playlists: Flow<List<PlaylistSource>> = store.data
        .map { p -> playlistsMemo.get(p, null, 0) { decodePlaylists(p[Keys.playlists]) } }
        .distinctUntilChanged()

    val epgSources: Flow<List<EpgSource>> = store.data
        .map { p -> epgsMemo.get(p, null, 0) { decodeEpgs(p[Keys.epgs]) } }
        .distinctUntilChanged()

    val settings: Flow<LiveTvSettings> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId, com.nuvio.tv.mobile.PhoneOwnMenu.state) { p0, id, _ ->
        com.nuvio.tv.mobile.PhoneOwnMenu.over(settingsMemo.get(p0, null, id) { buildSettings(withMyMenu(p0, id)) }, id)
    }.distinctUntilChanged()
        // The redesigned screens paint the picked background without each reading settings.
        .onEach { com.nuvio.tv.livetv.mui.Mui.backdrop = it.guideBackdrop; com.nuvio.tv.livetv.mui.Mui.use24h = it.use24HourClock }

    /**
     * Channels and groups hidden in every profile that uses Live TV. No one sees them, so the
     * guide doesn't store their listings (big providers' hidden groups made the guide database
     * many times bigger than what anyone looks at).
     */
    val hiddenEverywhere: Flow<HiddenEverywhere> = store.data.map { p ->
        val ids = listOf(1) + p.asMap().keys.mapNotNull { k ->
            SEEDED.find(k.name)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { runCatching { p[booleanPreferencesKey(k.name)] }.getOrNull() == true }
        }
        HiddenEverywhere(ids.distinct().map { id ->
            val v = profileView(p, id)
            val hiddenGroups = v[Keys.hiddenGroups] ?: emptySet()
            // Channels this profile still shows somewhere else: in Favorites, in a group of its
            // own, or copied into another group. Their own group being hidden doesn't hide them.
            // Kept by the original channel's tag: listings are stored per original channel.
            val kept = HashSet<String>()
            decodeStringList(v[Keys.favorites]).forEach { kept += ChannelPlacement.baseKeyOf(it) }
            decodeCustomGroups(v[Keys.customGroups]).forEach { g ->
                if (g.id !in hiddenGroups) g.channelKeys.forEach { kept += ChannelPlacement.baseKeyOf(it) }
            }
            decodeListMap(v[Keys.channelCopies]).forEach { (groupId, keys) ->
                if (groupId !in hiddenGroups) keys.forEach { kept += ChannelPlacement.baseKeyOf(it) }
            }
            HiddenView(v[Keys.hiddenChannels] ?: emptySet(), hiddenGroups, kept)
        })
    }.distinctUntilChanged()

    suspend fun currentHiddenEverywhere(): HiddenEverywhere = hiddenEverywhere.first()

    /**
     * Older phone versions named a playlist's built-in guide differently from the TV, so a channel
     * matched to it by hand there (and synced here) pointed at a guide this TV didn't know. Old
     * name -> this TV's name, filled in by the repository from the current built-in guides.
     */
    internal val guideIdAliases = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    private fun LiveUserState.withGuideAliases(aliases: Map<String, String>): LiveUserState {
        if (aliases.isEmpty() || epgOverrides.values.none { it.sourceId in aliases }) return this
        return copy(epgOverrides = epgOverrides.mapValues { (_, a) -> aliases[a.sourceId]?.let { a.copy(sourceId = it) } ?: a })
    }

    val userState: Flow<LiveUserState> = kotlinx.coroutines.flow.combine(store.data, deviceStore.data, profileManager.activeProfileId, guideIdAliases) { p0, d, id, aliases ->
        userStateMemo.get(p0, d, id) { buildUserState(profileView(p0, id), d).withPrivatePlaylists(privatelyHiddenPlaylists(p0, id)) }.withGuideAliases(aliases)
    // Read off the main thread: this runs on every settings change, and on a slow box with
    // memory nearly full it used to hold up the screen until Android closed the app.
    }.flowOn(Dispatchers.Default).distinctUntilChanged()

    suspend fun currentPlaylists(): List<PlaylistSource> = playlists.first()
    suspend fun currentEpgSources(): List<EpgSource> = epgSources.first()
    suspend fun currentSettings(): LiveTvSettings = settings.first()

    // ---------- sources ----------

    suspend fun updatePlaylists(transform: (List<PlaylistSource>) -> List<PlaylistSource>) = sourceMutations.withLock {
        var removed = emptySet<String>()
        store.edit { p ->
            val before = decodePlaylists(p[Keys.playlists])
            val after = claimNewPlaylists(p, before, transform(before))
            removed = before.map { it.id }.toSet() - after.map { it.id }.toSet()
            p[Keys.playlists] = encodePlaylists(after)
        }
        noteRemovedSources(removed)
    }

    suspend fun updateEpgSources(transform: (List<EpgSource>) -> List<EpgSource>) {
        var removed = emptySet<String>()
        store.edit { p ->
            val before = decodeEpgs(p[Keys.epgs])
            val after = claimNewEpgs(p, before, transform(before))
            removed = before.map { it.id }.toSet() - after.map { it.id }.toSet()
            p[Keys.epgs] = encodeEpgs(after)
        }
        noteRemovedSources(removed)
    }

    suspend fun removedSourceIds(): Set<String> = deviceStore.data.first()[Keys.removedSources] ?: emptySet()

    suspend fun forgetRemovedSources(ids: Set<String>) {
        if (ids.isEmpty()) return
        deviceStore.edit { it[Keys.removedSources] = (it[Keys.removedSources] ?: emptySet()) - ids }
    }

    // ---------- calendar (synced with the rest of Live TV's settings) ----------

    /** Shows whose bell is rung (this profile's): a JSON list (see CalendarFollow). */
    val calendarFollows: Flow<String> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
        mineOrShared(p, Keys.calendarFollows, id)
    }.distinctUntilChanged()

    /** Shows hidden from this profile's Calendar: a JSON list of { id, name }. */
    val calendarHiddenShows: Flow<String> = kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
        mineOrShared(p, Keys.calendarHiddenShows, id)
    }.distinctUntilChanged()

    /** The channel picked for each network ("Always use the channel I pick for FX"): a JSON object. */
    val calendarChannelPicks: Flow<String> = store.data.map { it[Keys.calendarChannelPicks] ?: "" }.distinctUntilChanged()

    /** "Fix match": the title picked by hand for a recorded show or an On Demand title (JSON object). */
    val titleMatchFixes: Flow<String> = store.data.map { it[Keys.titleMatchFixes] ?: "" }.distinctUntilChanged()

    /** Where you'd got to in each recording (JSON object), kept the same on every TV and phone by account sync. */
    val recordingWatched: Flow<String> = store.data.map { it[Keys.recordingWatched] ?: "" }.distinctUntilChanged()

    /** The Calendar's Live TV plans ("record when it's in my guide", "record every new episode"), as JSON. */
    val calendarPlans: Flow<String> = store.data.map { it[Keys.calendarPlans] ?: "" }.distinctUntilChanged()

    /**
     * The Home-list channels (My Lists) made in the active profile, as JSON. They live in this store, not just on the TV, so Google
     * Drive and cloud sync carry them to another TV or back after a reinstall. "" until a TV has saved them once. What is playing
     * now stays on each TV. Each profile has its own copy (the first profile keeps the original key, the others use "_p<id>").
     */
    val listChannelDefs: Flow<String> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id -> p[my(Keys.listChannels, id)] ?: "" }
            .distinctUntilChanged()


    internal val guideChannelFilters = store.data.map { readGuideChannelFilters(it) }.distinctUntilChanged()

    internal suspend fun editGuideChannelFilters(transform: (GuideChannelFilters) -> GuideChannelFilters) {
        store.edit { values ->
            val before = readGuideChannelFilters(values)
            val after = transform(before)
            if (after.language != before.language) values[Keys.guideFilterLanguage] = after.language
            if (after.includeUnknown != before.includeUnknown) values[Keys.guideFilterIncludeUnknown] = after.includeUnknown
            if (after.listings != before.listings) values[Keys.guideFilterListings] = after.listings.name
        }
    }

    private fun readGuideChannelFilters(values: Preferences) = GuideChannelFilters(
        language = values[Keys.guideFilterLanguage].orEmpty(),
        includeUnknown = values[Keys.guideFilterIncludeUnknown] ?: true,
        listings = GuideListings.entries.firstOrNull { it.name == values[Keys.guideFilterListings] } ?: GuideListings.ALL,
    )
    suspend fun updateSettings(transform: (LiveTvSettings) -> LiveTvSettings) {
        store.edit { p ->
            val previous = buildSettings(withMyMenu(p, currentProfile))
            // A phone with its own menu keeps the menu part of the change to itself.
            val next = com.nuvio.tv.mobile.PhoneOwnMenu.split(transform(com.nuvio.tv.mobile.PhoneOwnMenu.over(previous, currentProfile)), previous, currentProfile)
            if (next == previous && com.nuvio.tv.mobile.PhoneOwnMenu.of(currentProfile) != null) return@edit
            // A first compression edit must not materialize portable defaults and trigger sync.
            if (previous.recordingOptimization != next.recordingOptimization &&
                previous.copy(recordingOptimization = next.recordingOptimization) == next) {
                p[Keys.recordingOptimization] = if (next.recordingOptimization == "HEVC") "HEVC" else "OFF"
            } else writeSettings(p, next)
        }
    }

    /** The logo picked for a channel ("Change Logo"); null puts its own back. */
    /**
     * The kind of catch-up link each playlist answers (see LiveTvPlayerHooks.catchupForms), kept
     * on this TV across restarts (not synced: it's about this TV's connection to the provider).
     * Without it, the first replay after every restart went through every kind of link again.
     */
    internal val catchupLinkPrefs by lazy { context.getSharedPreferences("livetv_catchup_links", Context.MODE_PRIVATE) }

    internal val oncePrefs by lazy { context.getSharedPreferences("livetv_once", Context.MODE_PRIVATE) }

    /** Picture shape chosen per channel (channels left on Auto aren't listed). */
    val pictureShapes: Flow<Map<String, String>> = store.data.map { decodeStringMap(it[Keys.pictureShapes]) }

    // ---------- Sports ----------
    // Kept with Live TV's settings so Google Drive sync carries them to your other TVs too.

    /** Sports settings and channel fixes (JSON, read by the Sports page). */
    val sportsSettingsJson: Flow<String?> = store.data.map { it[Keys.sports] }.distinctUntilChanged()

    /**
     * Sports on/off for the profile in use (Settings → Sidebar): its own copy when it has
     * one, null when it hasn't chosen yet (then the shared Sports settings' choice stands).
     */
    val sportsShowInSidebar: Flow<Boolean?> =
        com.nuvio.tv.mobile.PhoneOwnMenu.choose(kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id ->
            p[my(Keys.sportsInSidebar, id, groupsOf(p))]
        }, profileManager.activeProfileId) { it.sports }.distinctUntilChanged()

    /** Sports on/off for the profile in use, right now (its own copy, else the shared choice). */
    suspend fun sportsShowInSidebarNow(): Boolean {
        com.nuvio.tv.mobile.PhoneOwnMenu.of(currentProfile)?.let { return it.sports }
        val p = store.data.first()
        return sportsFlagFor(p, currentProfile)
    }

    /** Sports on/off for the profile in use (matched profiles: their group's one copy). */
    suspend fun setSportsShowInSidebar(on: Boolean) {
        if (com.nuvio.tv.mobile.PhoneOwnMenu.edit(currentProfile) { it.copy(sports = on) }) return
        store.edit { p ->
            val owner = groupsOf(p).owner(currentProfile)
            p[own(Keys.sportsInSidebar, owner)] = on
            // The first profile's choice also stays in the shared Sports settings, where older
            // versions and sync read it.
            if (owner <= 1) p[Keys.sports] = withSportsFlag(p[Keys.sports], on)
        }
    }

    /** What this profile follows in Sports (JSON). */
    val sportsMineJson: Flow<String?> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id -> profileView(p, id)[Keys.sportsMine] }
            .distinctUntilChanged()

    /** This profile's Live TV and Sports rows on Nuvio's home screen (JSON). */
    val homeRowsJson: Flow<String?> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.activeProfileId) { p, id -> profileView(p, id)[Keys.homeRows] }
            .distinctUntilChanged()

    suspend fun editSportsSettings(transform: (String?) -> String) {
        store.edit { p ->
            val before = p[Keys.sports]
            val after = transform(before)
            val owner = groupsOf(p).owner(currentProfile)
            if (com.nuvio.tv.mobile.PhoneOwnMenu.edit(currentProfile) { it.copy(sports = sportsFlagFromJson(after)) }) {
                p[Keys.sports] = withSportsFlag(after, sportsFlagFromJson(before)) // The phone's own menu: the launcher's on/off stays
            } else if (owner <= 1) {
                // The first profile: the shared settings are its copy; its own on/off follows them.
                p[Keys.sports] = after
                p[Keys.sportsInSidebar] = sportsFlagFromJson(after)
            } else {
                // Other profiles: the shared settings keep the first profile's on/off. If this
                // edit changed the on/off, that change is this profile's own choice. The change
                // is measured against this profile's own on/off before the edit (the edit starts
                // from what this profile sees), not the shared settings' on/off.
                val newFlag = sportsFlagFromJson(after)
                if (newFlag != sportsFlagFor(p, currentProfile)) p[own(Keys.sportsInSidebar, owner)] = newFlag
                p[Keys.sports] = withSportsFlag(after, sportsFlagFromJson(before))
            }
        }
    }

    suspend fun editSportsMine(transform: (String?) -> String) {
        store.edit { p ->
            val id = currentProfile
            p[my(Keys.sportsMine, id)] = transform(profileView(p, id)[Keys.sportsMine])
        }
    }

    /** Manage VOD Groups: which groups show, their order and names, saved together (Done). */
    suspend fun saveVodGroups(hidden: Set<String>, order: List<String>, names: Map<String, String>) {
        store.edit { p ->
            p[my(Keys.vodHiddenCategories)] = hidden
            p[my(Keys.vodGroupOrder)] = encodeStringList(order)
            p[Keys.vodGroupNames] = encodeStringMap(names.filterValues { it.isNotBlank() })
        }
    }

    /** Account details per playlist (expiry, connections), as the provider last reported them. */
    val playlistAccounts: Flow<Map<String, com.nuvio.tv.livetv.model.PlaylistAccount>> = deviceStore.data.map { p ->
        val out = HashMap<String, com.nuvio.tv.livetv.model.PlaylistAccount>()
        runCatching {
            val o = JSONObject(p[Keys.playlistAccounts] ?: "{}")
            o.keys().forEach { id ->
                val a = o.optJSONObject(id) ?: return@forEach
                out[id] = com.nuvio.tv.livetv.model.PlaylistAccount(
                    expiresAtMs = a.optLong("exp"),
                    status = a.optString("status"),
                    maxConnections = a.optInt("max"),
                    activeConnections = a.optInt("active"),
                    checkedAtMs = a.optLong("checked")
                )
            }
        }
        out
    }.distinctUntilChanged()

    /** Which playlists each profile doesn't show (profile id → playlist ids). */
    val hiddenPlaylistsByProfile: Flow<Map<Int, Set<String>>> =
        kotlinx.coroutines.flow.combine(store.data, profileManager.profiles) { p, profiles ->
            profiles.associate { it.id to (profileView(p, it.id)[Keys.hiddenPlaylists] ?: emptySet()) }
        }.distinctUntilChanged()

    suspend fun toggleFavorite(key: String) {
        store.edit { p ->
            val cur = decodeStringList(p[my(Keys.favorites)])
            p[my(Keys.favorites)] = encodeStringList(if (key in cur) cur - key else cur + key)
        }
    }

    suspend fun clearFavorites() {
        store.edit { it[my(Keys.favorites)] = encodeStringList(emptyList()) }
    }

    // ---------- Channels renamed in the playlist ----------
    // Everything kept per channel key, in every profile: favorites, recents, last channels,
    // hidden channels, groups you made, channel order and copies, reminders, and the per-channel
    // renames, logos, numbers, guide choices, picture shapes, audio and quality.

    internal val keyLists = setOf("favorites", "recent")
    internal val keySingles = setOf("last_channel", "previous_channel")
    internal val keyListMaps = setOf("channel_order", "channel_copies")
    internal val keyMaps = setOf(
        "channel_names", "channel_logos", "channel_numbers", "epg_overrides",
        "picture_shapes", "channel_audio", "channel_quality"
    )

    suspend fun renamedChannelsChecked(): Boolean = deviceStore.data.first()[Keys.renamedChannelsChecked] == true

    /** Every channel key something is saved for (see above). Copies count as their original. */
    suspend fun channelKeysInUse(): Set<String> {
        val out = HashSet<String>()
        fun collect(p: Preferences) = p.asMap().forEach { (k, v) ->
            val base = k.name.replace(PROFILE_SUFFIX, "")
            when (base) {
                in keyLists -> decodeStringList(v as? String).forEach { out += ChannelPlacement.baseKeyOf(it) }
                in keySingles -> (v as? String)?.takeIf { it.isNotEmpty() }?.let { out += ChannelPlacement.baseKeyOf(it) }
                "hidden_channels" -> (v as? Set<*>)?.forEach { if (it is String) out += ChannelPlacement.baseKeyOf(it) }
                "custom_groups" -> decodeCustomGroups(v as? String).forEach { g -> g.channelKeys.forEach { out += ChannelPlacement.baseKeyOf(it) } }
                in keyListMaps -> decodeListMap(v as? String).values.forEach { list -> list.forEach { out += ChannelPlacement.baseKeyOf(it) } }
                "reminders" -> decodeReminders(v as? String).forEach { out += ChannelPlacement.baseKeyOf(it.channelKey) }
                in keyMaps -> decodeStringMap(v as? String).keys.forEach { out += ChannelPlacement.baseKeyOf(it) }
            }
        }
        collect(store.data.first())
        collect(deviceStore.data.first())
        return out
    }

    suspend fun clearRecent() {
        store.edit {
            it[my(Keys.recent)] = encodeStringList(emptyList())
            it[my(Keys.recentGroups)] = encodeStringMap(emptyMap())
        }
    }

    /** Remembers the group [key] was opened from, for Recently Watched (only channels still in it are kept). */
    suspend fun setRecentGroup(key: String, groupId: String) {
        // Recently Watched is kept on the original channel, whichever spot it was opened from.
        val base = ChannelPlacement.baseKeyOf(key)
        store.edit { p ->
            val recent = decodeStringList(p[my(Keys.recent)]).toSet()
            val map = decodeStringMap(p[my(Keys.recentGroups)]).filterKeys { it in recent && it != base }
            p[my(Keys.recentGroups)] = encodeStringMap(map + (base to groupId))
        }
    }

    /** [addToRecent] false: adult channels, which never go in Recently watched. */
    suspend fun recordWatched(key: String, addToRecent: Boolean = true) {
        // Last/previous/recent are kept on the original channel, whichever spot was watched.
        val base = ChannelPlacement.baseKeyOf(key)
        // A game must not replace the last/previous Live TV channel, even for auto-resume.
        val sourceId = base.substringBefore('|')
        if (currentPlaylists().any { it.id == sourceId && it.sportsOnly }) return
        store.edit { p ->
            val last = p[my(Keys.lastChannel)]
            if (last != null && last != base) p[my(Keys.previousChannel)] = last
            p[my(Keys.lastChannel)] = base
            if (addToRecent) {
                val recent = decodeStringList(p[my(Keys.recent)]).filter { it != base }
                p[my(Keys.recent)] = encodeStringList((listOf(base) + recent).take(30))
            }
        }
    }

    suspend fun setLastGroup(groupId: String) {
        // A search is temporary. Keep the last real group even when playback starts in the results.
        if (groupId == ChannelGroup.SEARCH) return
        store.edit { it[my(Keys.lastGroup)] = groupId }
    }

    /** Playlists folded away in the guide's group list; kept between visits. */
    suspend fun collapsedPlaylists(): Set<String> =
        store.data.first()[my(Keys.collapsedPlaylists)] ?: emptySet()

    /**
     * Only portable setup changes trigger automatic export. The initial stored snapshot still
     * emits once, as before; callers drop it because startup performs its own reconciliation.
     * VPN profiles/selections live outside DataStore and use their existing backup observer.
     */
    val changes: Flow<Unit> = channelFlow {
        val externalChanges = Channel<Unit>(Channel.CONFLATED)
        // Listen before taking the initial stored snapshot. A native edit during startup is
        // buffered until after the initial emission, so callers' drop(1) cannot discard it.
        val observers = mutableListOf<AutoCloseable>()
        try {
            observers += com.nuvio.vpn.android.VpnPlaybackProtection.observeBackupChanges { externalChanges.trySend(Unit) }
            observers += usenetBackup.observeChanges { externalChanges.trySend(Unit) }
            observers += playbackBackup.observeChanges { externalChanges.trySend(Unit) }
            launch { com.nuvio.tv.settings.sharing.SharingPolicy.state.drop(1).collect { externalChanges.trySend(Unit) } }
            launch { sharingNative.changes.drop(1).collect { externalChanges.trySend(Unit) } }
            launch { com.nuvio.tv.settings.sharing.SharingPolicy.events.drop(1).collect {externalChanges.trySend(Unit)} }
            observers += sharedSettings.observeChanges { externalChanges.trySend(Unit) }
            val preferenceSnapshotReady = kotlinx.coroutines.CompletableDeferred<Unit>()
            launch {
                preferenceSettings.changes.collect {
                    if (!preferenceSnapshotReady.complete(Unit)) externalChanges.trySend(Unit)
                }
            }
            val projection = SetupSyncProjection({ DeviceSettingsBackup.isRecordingOptimization(it) ||
                (it in SYNC_EXCLUDED && DeviceSettingsBackup.wireName(it) == null) }, ::syncString)
            var previous = projection.values(store.data.first())
            preferenceSnapshotReady.await()
            send(Unit)
            launch { for (change in externalChanges) send(Unit) }
            store.data.collect { stored ->
                val current = projection.values(stored)
                if (current != previous) {
                    previous = current
                    send(Unit)
                }
            }
        } finally {
            observers.asReversed().forEach { it.close() }
            externalChanges.close()
        }
    }

    suspend fun exportForSync(): JSONObject = com.nuvio.tv.settings.sharing.SharingTransactions.whenQuiet { exportForSyncOnce() }

    private suspend fun exportForSyncOnce(): JSONObject {
        val sharingStamp=com.nuvio.tv.settings.sharing.SharingTransactions.snapshot()
        migrateLegacyUsenet()
        val p = rawStore.data.first()
        val out = JSONObject()
        p.asMap().forEach { (key, value) ->
            val name = key.name
            if (DeviceSettingsBackup.isRecordingOptimization(name)) return@forEach
            val wire = DeviceSettingsBackup.wireName(name)
            if (wire == null && (name in SYNC_EXCLUDED || isExternalBackupKey(name))) return@forEach
            val entry = when (value) {
                is Boolean -> JSONObject().put("t", "b").put("v", value)
                is Int -> JSONObject().put("t", "i").put("v", value)
                is Long -> JSONObject().put("t", "l").put("v", value)
                is Set<*> -> JSONObject().put("t", "s").put("v", JSONArray(value.map { it.toString() }))
                is String -> {
                    JSONObject().put("t", "str").put("v", syncString(name, value))
                }
                else -> null
            } ?: return@forEach
            out.put(wire ?: name, entry)
        }
        // Include the untouched opt-in default, so an explicit settings-only restore
        // can turn cleanup back off on a device where it was previously enabled.
        if (!out.has(Keys.cleanVodGroupNames.name)) {
            out.put(Keys.cleanVodGroupNames.name, JSONObject().put("t", "b").put("v", false))
        }
        val vpnKey = stringPreferencesKey(com.nuvio.vpn.android.VpnBackup.KEY)
        val vpn = com.nuvio.vpn.android.VpnBackup.prepareExport(context, p[vpnKey])
        if (p[vpnKey] != null) rawStore.edit { it.remove(vpnKey) }
        out.put(com.nuvio.vpn.android.VpnBackup.KEY, JSONObject().put("t", "str").put("v", vpn))
        usenetBackup.exportInto(out)
        playbackBackup.exportInto(out)
        sharedSettings.exportInto(out)
        preferenceSettings.exportInto(out)
        sharingExport(out)
        com.nuvio.tv.settings.sharing.SharingTransactions.verify(sharingStamp)
        return DeviceSettingsBackup.withoutRecordingOptimization(out)
    }

    /** A deliberate backup also includes playback choices that automatic sync keeps on each TV. */
    suspend fun exportForBackup(includeNetworkFolder: Boolean = true): JSONObject =
        com.nuvio.tv.settings.sharing.SharingTransactions.whenQuiet { exportForBackupOnce(includeNetworkFolder) }

    private suspend fun exportForBackupOnce(includeNetworkFolder: Boolean): JSONObject {
        val sharingStamp=com.nuvio.tv.settings.sharing.SharingTransactions.snapshot()
        val data = exportForSyncOnce()
        val sharingValues=JSONObject();sharingExport(sharingValues,true)
        data.put(com.nuvio.tv.settings.sharing.SharingBackup.KEY,JSONObject(com.nuvio.tv.settings.sharing.SharingBackup.encode((kotlinx.serialization.json.Json.parseToJsonElement(sharingValues.toString()) as kotlinx.serialization.json.JsonObject)).toString()))
        data.put(com.nuvio.tv.settings.sharing.SharingPolicy.KEY,JSONObject().put("t","str").put("v",com.nuvio.tv.settings.sharing.SharingPolicy.current.encode()))
        playbackBackup.exportInto(data, includeDefaults = true)
        val local = JSONObject()
        val stored = rawStore.data.first()
        val effective = buildSettings(stored)
        fun boolean(name: String, value: Boolean) { local.put(name, JSONObject().put("t", "b").put("v", value)) }
        fun string(name: String, value: String) { local.put(name, JSONObject().put("t", "str").put("v", value)) }
        string("recording_optimization", effective.recordingOptimization)
        boolean("audio_passthrough", effective.audioPassthrough)
        boolean("adaptive_live_buffer", effective.adaptiveLiveBufferEnabled)
        boolean("match_frame_rate", effective.matchFrameRate)
        string("buffer_size", effective.bufferSize)
        string("frame_rate_mode", effective.frameRateMode)
        string("aspect_mode", effective.aspectMode)
        if (includeNetworkFolder) {
            NetworkFolderStore.config(context)?.let { string(DeviceSettingsBackup.NETWORK_FOLDER, NetworkFolderStore.toJson(it)) }
        }
        stored.asMap().forEach { (key, value) ->
            if (DeviceSettingsBackup.includes(key.name)) {
                if (!local.has(key.name)) local.put(key.name, JSONObject().put("t", if (value is Boolean) "b" else "str").put("v", value))
            }
        }
        com.nuvio.tv.settings.sharing.SharingTransactions.verify(sharingStamp)
        return data.put(DeviceSettingsBackup.KEY, DeviceSettingsBackup.encode(local, playbackBackup.exportDeviceSettings(), LauncherDeviceBackup.export(context)))
    }

    /** Explicit settings-only backups are valid too; automatic sync retains its empty-source guard. */
    fun canRestoreBackup(data: JSONObject): Boolean = syncHasSources(data) || DeviceSettingsBackup.decode(data) != null ||
        DeviceSettingsBackup.legacyRecordingOptimization(data).length() > 0

    /** Explicit file/Drive restore; old backups without device choices leave them untouched. */
    suspend fun importFromBackup(data: JSONObject): Set<String> {
        val sharingBackup=com.nuvio.tv.settings.sharing.SharingBackup.decode((kotlinx.serialization.json.Json.parseToJsonElement(data.toString()) as kotlinx.serialization.json.JsonObject))
        sharingBackup?.second?.forEach { (key,value) -> com.nuvio.tv.settings.sharing.SharingTransfer.incoming(key,value,true) }
        val device = DeviceSettingsBackup.decode(data)
        val local = DeviceSettingsBackup.legacyRecordingOptimization(data)
        device?.getJSONObject("liveTv")?.let { choices ->
            choices.keys().forEach { name -> local.put(name, choices.get(name)) }
        }
        device?.let { playbackBackup.validateDeviceSettings(it.getJSONObject("playback")) }
        usenetBackup.validate(data)
        playbackBackup.validate(data)
        sharedSettings.validate(data)
        preferenceSettings.validate(data)
        DeviceSettingsBackup.validateLiveChoices(data)
        // A settings-only backup must not empty the target's existing providers or VPN profiles.
        val setup = if ((device != null || local.length() > 0) && !syncHasSources(data)) exportForSync().also { current ->
            data.keys().forEach { name ->
                if (SyncParts.partOf(name) !in setOf(SyncPart.LOGINS, SyncPart.VPN)) current.put(name, data.get(name))
            }
        } else data
        preferenceSettings.combineBackup(setup)
        val changed = importFromSync(com.nuvio.tv.livetv.sync.projectXtreamBackupHosts(setup, currentPlaylists()))
        DeviceSettingsBackup.networkFolder(device)?.let { folder ->
            check(kotlinx.coroutines.withContext(Dispatchers.IO) { NetworkFolderStore.restoreFromBackup(context, folder) }) {
                "Unable to restore the network folder"
            }
        }
        if (local.length() > 0) {
            rawStore.edit { p ->
                local.keys().forEach { name ->
                    if (DeviceSettingsBackup.includes(name) && (DeviceSettingsBackup.isRecordingOptimization(name) ||
                        DeviceSettingsBackup.wireName(name)?.let(data::has) != true)) {
                        val entry = local.getJSONObject(name)
                        when (entry.getString("t")) {
                            "b" -> p[booleanPreferencesKey(name)] = entry.getBoolean("v")
                            "str" -> p[stringPreferencesKey(name)] = entry.getString("v")
                        }
                    }
                }
            }
        }
        device?.let {
            it.optJSONObject("launcher")?.let { saved -> LauncherDeviceBackup.restore(context, saved) }
            playbackBackup.restoreDeviceSettings(TvSharedSettingsSync.legacyPlaybackChoices(it.getJSONObject("playback"), data))
        }
        data.optJSONObject(com.nuvio.tv.settings.sharing.SharingPolicy.KEY)?.optString("v")?.let { policy ->
            com.nuvio.tv.settings.sharing.SharingPolicy.save(com.nuvio.tv.settings.sharing.SharingRules.decode(policy))
        }
        sharingBackup?.let { (rules,values) ->
            val token=com.nuvio.tv.settings.sharing.SharingTransactions.begin()
            try {
                sharingRestore(JSONObject(values.toString()),true)
                com.nuvio.tv.settings.sharing.SharingPolicy.save(rules)
            } finally { com.nuvio.tv.settings.sharing.SharingTransactions.finish(token) }
        }
        return changed
    }

    /** Whether a setup from [exportForSync] has any playlist or guide in it. */
    fun syncHasSources(data: JSONObject?): Boolean {
        if (data == null) return false
        fun raw(key: String) = data.optJSONObject(key)?.optString("v")
        return UsenetBackup.hasSources(data) ||
            runCatching { (JSONObject(raw(com.nuvio.vpn.android.VpnBackup.KEY).orEmpty()).optJSONArray("profiles")?.length() ?: 0) > 0 }.getOrDefault(false) ||
            runCatching { decodePlaylists(raw(Keys.playlists.name)).isNotEmpty() }.getOrDefault(false) ||
            runCatching { decodeEpgs(raw(Keys.epgs.name)).isNotEmpty() }.getOrDefault(false)
    }

    /** Replaces this TV's Live TV setup with [incoming] from [exportForSync], keeping per-TV state. */
    suspend fun importFromSync(incoming: JSONObject): Set<String> = sourceMutations.withLock {
        val sharingTransaction=com.nuvio.tv.settings.sharing.SharingTransactions.begin()
        try {

        // Filter before portable adapters inspect aliases, as well as before DataStore writes.
        val data = DeviceSettingsBackup.withoutRecordingOptimization(incoming, stripDeviceSnapshot = true)
        usenetBackup.validate(data)
        playbackBackup.validate(data)
        sharedSettings.validate(data)
        preferenceSettings.validate(data)
        DeviceSettingsBackup.validateLiveChoices(data)
        migrateLegacyUsenet()
        data.optJSONObject(com.nuvio.vpn.android.VpnBackup.KEY)?.optString("v")?.let {
            com.nuvio.vpn.android.VpnBackup.restoreSetup(context, it)
        }
        usenetBackup.restoreFrom(data)
        playbackBackup.restoreFrom(data)
        sharedSettings.restoreFrom(data)
        preferenceSettings.restoreFrom(data)
        // Playlists whose address or login changed, and guides whose link or user agent changed: they need downloading again.
        val changed = HashSet<String>()
        rawStore.edit { p ->
            val localPlaylists = decodePlaylists(p[Keys.playlists]).associateBy { it.id }
            val localEpgs = decodeEpgs(p[Keys.epgs]).associateBy { it.id }
            // Remove synced keys the other TV doesn't have, then write everything it does.
            p.asMap().keys.filter { !DeviceSettingsBackup.isRecordingOptimization(it.name) &&
                (isExternalBackupKey(it.name) || (it.name !in SYNC_EXCLUDED && !data.has(it.name))) }.forEach {
                @Suppress("UNCHECKED_CAST")
                p.remove(it as Preferences.Key<Any>)
            }
            data.keys().forEach { wire ->
                val nativeName = DeviceSettingsBackup.localName(wire)
                val name = nativeName ?: wire
                if (DeviceSettingsBackup.isRecordingOptimization(wire) || DeviceSettingsBackup.isRecordingOptimization(name)) return@forEach
                if (nativeName == null && (name in SYNC_EXCLUDED || isExternalBackupKey(name))) return@forEach
                val e = data.optJSONObject(wire) ?: return@forEach
                val subtitleRange = when (name) {
                    Keys.subtitleSizePercent.name -> LiveSubtitleAppearance.SIZE_RANGE
                    Keys.subtitleVerticalOffsetPercent.name -> LiveSubtitleAppearance.VERTICAL_OFFSET_RANGE
                    else -> null
                }
                if (subtitleRange != null) {
                    val value = e.opt("v") as? Number
                    if (e.optString("t") == "i" && value != null) {
                        p[intPreferencesKey(name)] =
                            value.toLong().coerceIn(subtitleRange.first.toLong(), subtitleRange.last.toLong()).toInt()
                    }
                    return@forEach
                }
                when (e.optString("t")) {
                    "b" -> p[booleanPreferencesKey(name)] = e.optBoolean("v")
                    "i" -> p[intPreferencesKey(name)] = e.optInt("v")
                    "l" -> p[androidx.datastore.preferences.core.longPreferencesKey(name)] = e.optLong("v")
                    "s" -> {
                        val arr = e.optJSONArray("v") ?: JSONArray()
                        p[stringSetPreferencesKey(name)] = (0 until arr.length()).map { arr.getString(it) }.toSet()
                    }
                    "str" -> {
                        var v = e.optString("v")
                        // Keep this TV's download status for sources it already had.
                        if (name == Keys.playlists.name) {
                            v = encodePlaylists(decodePlaylists(v).map { r ->
                                localPlaylists[r.id]?.let { l ->
                                    if (l.url != r.url || l.xtreamServer != r.xtreamServer || l.xtreamUsername != r.xtreamUsername ||
                                        l.xtreamPassword != r.xtreamPassword || l.xtreamBackupHosts != r.xtreamBackupHosts || l.sourceType != r.sourceType || l.stalkerConfig != r.stalkerConfig || l.userAgent != r.userAgent || l.streamFormat != r.streamFormat
                                    ) changed += r.id
                                    val lineupUrl = r.lineupM3uUrl ?: l.lineupM3uUrl.takeIf {
                                        l.isXtream && r.isXtream && l.xtreamServer == r.xtreamServer &&
                                            l.xtreamUsername == r.xtreamUsername && l.xtreamPassword == r.xtreamPassword
                                    }
                                    if (l.lineupM3uUrl != lineupUrl) changed += r.id
                                    r.copy(
                                        lineupM3uUrl = lineupUrl,
                                        lastUpdatedMs = l.lastUpdatedMs, lastError = l.lastError, channelCount = l.channelCount,
                                        serverTimezone = l.serverTimezone, catchupNoHlsSince = l.catchupNoHlsSince,
                                        dispatcharr = l.dispatcharr || r.dispatcharr,
                                        fallbackUserAgent = l.fallbackUserAgent.ifBlank { r.fallbackUserAgent }
                                    )
                                } ?: r
                            })
                        } else if (name == Keys.epgs.name) {
                            v = encodeEpgs(decodeEpgs(v).map { r ->
                                localEpgs[r.id]?.let { l ->
                                    // A new link or user agent from the other TV: downloaded again.
                                    if (l.url != r.url || l.userAgent != r.userAgent) changed += r.id
                                    r.copy(
                                        lastUpdatedMs = l.lastUpdatedMs, lastError = l.lastError, programCount = l.programCount,
                                        fallbackUserAgent = if (l.url == r.url) l.fallbackUserAgent.ifBlank { r.fallbackUserAgent } else ""
                                    )
                                } ?: r
                            })
                        }
                        p[stringPreferencesKey(name)] = v
                    }
                }
            }
            // A setup from an older version: its one-for-everything time shifts onto each source.
            moveTimeShifts(p)
        }
        sharingRestore(data)
        // A changed portal identity must refresh its catalogue too, even when the source id is unchanged.
        val portalIds = currentPlaylists().filter { it.isStalker }.mapTo(HashSet()) { it.id }
        (changed intersect portalIds).forEach { setOnDemandImportTime(it, 0L) }
        changed
        } finally { com.nuvio.tv.settings.sharing.SharingTransactions.finish(sharingTransaction) }
    }

    // ---------- JSON helpers ----------

    internal companion object {
        const val EPG_SEP = "\u0001"
        /**
         * Per-TV keys that sync never copies. Playback choices depend on this TV's screen, sound,
         * connection and memory, so each TV keeps its own.
         */
        private val SYNC_EXCLUDED_BASE = setOf(
            "last_channel", "previous_channel", "last_group", "recent", "on_demand_imports", "channel_quality", "developer_tools", "recording_storage", "detect_recording_commercials", "recording_optimization",
            "audio_passthrough", "buffer_size", "adaptive_live_buffer", "match_frame_rate", "frame_rate_mode", "aspect_mode",
            "remote_buttons_v1" // From the removed per-screen remote buttons: a TV that saved one never syncs it
        )
        internal val PROFILE_SUFFIX = Regex("""_p\d+$""")
        /** A playlist id (they are random UUIDs). */
        internal val PLAYLIST_ID = Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")
        /** Also matches each profile's own copy ("recent_p2"). */
        val SYNC_EXCLUDED = object : AbstractSet<String>() {
            override val size get() = SYNC_EXCLUDED_BASE.size
            override fun iterator() = SYNC_EXCLUDED_BASE.iterator()
            override fun contains(element: String) = element.replace(PROFILE_SUFFIX, "") in SYNC_EXCLUDED_BASE
        }
    }
}

/** Each profile's hidden channels and hidden groups (see [LiveTvPreferences.hiddenEverywhere]). */
/** One profile's hidden channels and groups, and the channels it shows elsewhere anyway. */
data class HiddenView(val channels: Set<String>, val groups: Set<String>, val kept: Set<String> = emptySet())

data class HiddenEverywhere(private val views: List<HiddenView>) {
    /**
     * True when no profile shows this channel (hidden itself, or its group is). A channel in
     * Favorites, in a group you made, or copied into another group is shown: its listings are
     * kept even when its own group is hidden. (They weren't: channels in your own groups whose
     * provider group was hidden had almost no guide.)
     */
    fun hides(channelKey: String, groupId: String): Boolean =
        views.isNotEmpty() && views.all { v ->
            channelKey !in v.kept && (channelKey in v.channels || groupId in v.groups)
        }
}

/**
 * Notflix Launcher: a read that hits the file mid-replace (seen once right at startup) threw out of an
 * uncaught collector and crashed the app. A failed read is retried a few times instead.
 */
private class RetryingReads(private val delegate: DataStore<Preferences>) : DataStore<Preferences> {
    override val data: kotlinx.coroutines.flow.Flow<Preferences> = delegate.data.retryWhen { cause, attempt ->
        if (cause is java.io.IOException && attempt < 5) { kotlinx.coroutines.delay(150L * (attempt + 1)); true } else false
    }
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        delegate.updateData(transform)
}
