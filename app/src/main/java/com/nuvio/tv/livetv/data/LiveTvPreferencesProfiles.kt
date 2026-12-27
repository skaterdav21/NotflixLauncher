package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.livetv.model.ChannelSort
import com.nuvio.tv.livetv.model.matchFrameRate
import com.nuvio.tv.livetv.model.LiveSubtitleAppearance
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.livetv.model.ZapMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.livetv.data.LiveTvPreferences.MatchGroups
import com.nuvio.tv.livetv.data.LiveTvPreferences.Companion.EPG_SEP
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

/**
 * Where profile [id] keeps [key]. A matched profile keeps its matched choices in its group's one
 * shared copy (under the group's lowest profile); its history and reminders stay its own.
 */
@JvmName("myString")
internal fun LiveTvPreferences.my(key: Preferences.Key<String>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<String> =
    stringPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))
@JvmName("mySet")
internal fun LiveTvPreferences.my(key: Preferences.Key<Set<String>>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<Set<String>> =
    stringSetPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))
@JvmName("myBool")
internal fun LiveTvPreferences.my(key: Preferences.Key<Boolean>, id: Int = currentProfile, g: MatchGroups = matchMemo): Preferences.Key<Boolean> =
    booleanPreferencesKey(com.nuvio.tv.settings.sharing.SharingLiveRouting.key(key.name,id,own(key,if(key.name in matchedKeyNames) g.owner(id) else id).name))
internal fun LiveTvPreferences.decodeMatch(raw: Set<String>?): MatchGroups = MatchGroups(
    raw.orEmpty().mapNotNull { e ->
        e.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet().takeIf { it.size >= 2 }
    }
)
internal fun LiveTvPreferences.groupsOf(p: Preferences): MatchGroups {
    val raw = p[Keys.profileMatch]
    synchronized(this) {
        if (raw == matchMemoRaw) return matchMemo
        val g = if (raw.isNullOrEmpty()) noMatches else decodeMatch(raw)
        matchMemoRaw = raw
        matchMemo = g
        return g
    }
}
internal fun LiveTvPreferences.encodeMatch(groups: List<Set<Int>>): Set<String> =
    groups.filter { it.size >= 2 }.map { g -> g.sorted().joinToString(",") }.toSet()
internal fun LiveTvPreferences.seededKey(id: Int) = booleanPreferencesKey("profile_seeded_p$id")
/** The menu choices were made per-profile later than the rest, so they have their own marker. */
internal fun LiveTvPreferences.menuSeededKey(id: Int) = booleanPreferencesKey("profile_menu_seeded_p$id")
/** Sports on/off as the shared Sports settings say (the first profile's choice; on when never set). */
internal fun LiveTvPreferences.sportsFlagFromJson(raw: String?): Boolean =
    runCatching { JSONObject(raw ?: "{}").optBoolean("showInSidebar", true) }.getOrDefault(true)
/** The shared Sports settings with their on/off set to [on] (everything else untouched). */
internal fun LiveTvPreferences.withSportsFlag(raw: String?, on: Boolean): String =
    runCatching { JSONObject(raw ?: "{}").put("showInSidebar", on).toString() }.getOrDefault(raw ?: "{}")
/** Sports on/off for profile [id]: its own copy when it has one, else the shared choice. */
internal fun LiveTvPreferences.sportsFlagFor(p: Preferences, id: Int): Boolean =
    p[my(Keys.sportsInSidebar, id, groupsOf(p))] ?: sportsFlagFromJson(p[Keys.sports])
/**
 * The stored data as profile [id] sees it: its own copies of the personal keys put in place
 * of the first profile's. A profile that hasn't been set up yet sees the first profile's.
 */
internal fun LiveTvPreferences.profileView(original: Preferences, id: Int): Preferences {
    val p=store.view(original,id)
    if (id <= 1) return p
    val g = groupsOf(p)
    val seeded = p[seededKey(id)] == true || g.groupOf(id) != null
    val m = p.toMutablePreferences()
    personalStringKeys.forEach { k ->
        val own = p[my(k, id, g)]
        if (own != null) m[k] = own else if (seeded) m.remove(k)
    }
    personalSetKeys.forEach { k ->
        val own = p[my(k, id, g)]
        if (own != null) m[k] = own else if (seeded) m.remove(k)
    }
    return m
}
/**
 * The first time a profile uses Live TV, it starts with a copy of the first profile's
 * favorites, hidden groups and so on; from then on each profile changes only its own.
 */
internal suspend fun LiveTvPreferences.seedProfile(id: Int) {
    if (id <= 1) return
    store.edit { p ->
        if (groupsOf(p).groupOf(id) != null) return@edit
        if (p[seededKey(id)] != true) {
            personalStringKeys.forEach { k -> if (p[my(k, id)] == null) p[k]?.let { p[my(k, id)] = it } }
            personalSetKeys.forEach { k -> if (p[my(k, id)] == null) p[k]?.let { p[my(k, id)] = it } }
            p[seededKey(id)] = true
        }
        // Sidebar choices became per-profile later: profiles set up before that still
        // start from today's shared menu, so nobody's menu changes on update.
        if (p[menuSeededKey(id)] != true) {
            menuBoolKeys.forEach { k -> if (p[own(k, id)] == null) p[k]?.let { p[own(k, id)] = it } }
            menuStringKeys.forEach { k -> if (p[own(k, id)] == null) p[k]?.let { p[own(k, id)] = it } }
            if (p[own(Keys.sportsInSidebar, id)] == null) p[own(Keys.sportsInSidebar, id)] = sportsFlagFromJson(p[Keys.sports])
            p[menuSeededKey(id)] = true
        }
    }
}
/**
 * Writes profile [from]'s Live TV choices (as [before] shows them to it) into profile [to]'s own
 * copy: favorites, custom groups, group and channel order, hidden groups and channels, On
 * Demand's order and hidden categories, Sports follows, Calendar shows and side-menu pages.
 */
internal fun LiveTvPreferences.writeChoices(p: MutablePreferences, before: Preferences, from: Int, to: Int) {
    val src = profileView(before, from)
    copiedStringKeys.forEach { k ->
        val v = src[k]
        if (v != null) p[own(k, to)] = v else p.remove(own(k, to))
    }
    personalSetKeys.forEach { k ->
        val v = src[k]
        if (v != null) p[own(k, to)] = v else p.remove(own(k, to))
    }
    copiedCalendarKeys.forEach { k ->
        val v = mineOrShared(before, k, from)
        if (v.isNotEmpty()) p[own(k, to)] = v else p.remove(own(k, to))
    }
    // The whole Sidebar setup goes too: which pages are on, their order, the page
    // the app opens on, how the menu looks, and Sports on/off.
    val menuSrc = buildSettings(withMyMenu(before, from))
    p[own(Keys.showInSidebar, to)] = menuSrc.showInSidebar
    p[own(Keys.onDemandEnabled, to)] = menuSrc.onDemandEnabled
    p[own(Keys.onDemandInSidebar, to)] = menuSrc.onDemandInSidebar
    p[own(Keys.recordingsInSidebar, to)] = menuSrc.recordingsInSidebar
    p[own(Keys.calendarInMenu, to)] = menuSrc.calendarInMenu
    p[own(Keys.sideMenuLine, to)] = menuSrc.sideMenuLine
    p[own(Keys.sideMenuNuTubeLine, to)] = menuSrc.sideMenuNuTubeLine
    p[own(Keys.sideMenuFit, to)] = menuSrc.sideMenuFit
    p[own(Keys.sideMenuOrder, to)] = menuSrc.sideMenuOrder
    p[own(Keys.openOn, to)] = menuSrc.openOn
    p[own(Keys.sideMenuHidden, to)] = menuSrc.sideMenuHidden
    p[own(Keys.sportsInSidebar, to)] = sportsFlagFor(before, from)
    if (to > 1) {
        p[seededKey(to)] = true
        p[menuSeededKey(to)] = true
    }
}
/** The Live TV home row shows for each of [targets] exactly when it shows for [sourceId]. */
internal fun LiveTvPreferences.followHomeRow(p: MutablePreferences, sourceId: Int, targets: Set<Int>) {
    val rowHidden = p[Keys.homeRowHiddenProfiles].orEmpty()
    val names = targets.map { it.toString() }.toSet()
    p[Keys.homeRowHiddenProfiles] =
        if (sourceId.toString() in rowHidden) rowHidden + names else rowHidden - names
}
/** Takes out everything kept for profile [id] alone (its own copies and set-up markers). */
suspend fun LiveTvPreferences.forgetProfile(id: Int) {
    if (id <= 1) return
    rawStore.edit { p ->
        p.asMap().keys.filter {it.name.endsWith("_p$id")}.forEach {
            @Suppress("UNCHECKED_CAST")
            p.remove(it as Preferences.Key<Any>)
        }
        personalStringKeys.forEach { p.remove(own(it, id)) }
        personalSetKeys.forEach { p.remove(own(it, id)) }
        copiedCalendarKeys.forEach { p.remove(own(it, id)) }
        menuStringKeys.forEach { p.remove(own(it, id)) }
        menuBoolKeys.forEach { p.remove(own(it, id)) }
        p.remove(own(Keys.sportsInSidebar, id))
        p.remove(seededKey(id))
        p.remove(menuSeededKey(id))
    }
    com.nuvio.tv.livetv.startup.StartPage.forget(context, id)
    com.nuvio.tv.mobile.PhoneOwnMenu.drop(id)
    forgetOwnPlaylists(id)
}
/**
 * Group by Playlist, switched on once for everyone (people with several playlists kept asking
 * where it was): the first time this version starts on a TV. Turned off after that, it stays
 * off: this TV remembers it's been done (kept per TV, not synced) and never does it again.
 */
/**
 * Launcher 1.2.5 gave each profile its own playlists and guides ("playlists_p2", "epgs_p2"...),
 * which this version doesn't read: it has one list for the TV and hides playlists per profile.
 * Once, on a TV coming from 1.2.5: every profile's playlists and guides go into the one list,
 * and each profile hides the playlists it didn't have (or had switched off), so every profile
 * sees what it saw before. The old per-profile copies are left where they are.
 */
internal suspend fun LiveTvPreferences.mergeProfilePlaylistsOnce() {
    val raw = rawStore.data.first()
    if (raw[Keys.sourcesPerProfile] != true || raw[Keys.profilePlaylistsMerged] == true) return
    val ids = (kotlinx.coroutines.withTimeoutOrNull(30_000) { profileManager.profiles.first { it.isNotEmpty() } } ?: return)
        .map { it.id }.filter { it > 1 }
    store.edit { p ->
        val base = decodePlaylists(p[Keys.playlists])
        val own = ids.associateWith { id -> decodePlaylists(raw[stringPreferencesKey("${Keys.playlists.name}_p$id")]) }
        val all = (base + own.values.flatten().map { it.copy(enabled = true) }).distinctBy { it.id }
        if (all.size > base.size) p[Keys.playlists] = encodePlaylists(all)
        val guides = (decodeEpgs(p[Keys.epgs]) +
            ids.flatMap { id -> decodeEpgs(raw[stringPreferencesKey("${Keys.epgs.name}_p$id")]) }).distinctBy { it.id }
        if (guides.isNotEmpty()) p[Keys.epgs] = encodeEpgs(guides)
        val baseIds = base.map { it.id }.toSet()
        val hideOn = mapOf(1 to all.map { it.id }.toSet() - baseIds) +
            own.mapValues { (_, list) -> all.map { it.id }.toSet() - list.filter { it.enabled }.map { it.id }.toSet() }
        hideOn.forEach { (id, hide) ->
            if (hide.isEmpty()) return@forEach
            p[my(Keys.hiddenPlaylists, id)] = (profileView(p, id)[Keys.hiddenPlaylists] ?: emptySet()) + hide
        }
    }
    rawStore.edit { it[Keys.profilePlaylistsMerged] = true }
}
internal suspend fun LiveTvPreferences.turnOnPlaylistGroupsOnce() {
    if (deviceStore.data.first()[Keys.groupPlaylistTurnedOn] == true) return
    store.edit { it[Keys.groupPlaylistHeadings] = true }
    deviceStore.edit { it[Keys.groupPlaylistTurnedOn] = true }
}
/**
 * The Sidebar choices are per Nuvio profile. The first profile keeps the original keys.
 * A profile that hasn't made its own choice yet sees the first profile's, so nothing changes
 * for people who already set their menu up. Matched profiles share their group's one copy.
 */
internal fun LiveTvPreferences.withMyMenu(original: Preferences, id: Int): Preferences {
    val p=store.view(original,id)
    val g = groupsOf(p)
    var m: MutablePreferences? = null
    fun mut(): MutablePreferences = m ?: p.toMutablePreferences().also { m = it }
    menuBoolKeys.forEach { k ->
        val value = p[my(k, id, g)]
        if (value != null) mut()[k] = value
    }
    menuStringKeys.forEach { k -> p[my(k, id, g)]?.let { mut()[k] = it } }
    return m ?: p
}
internal fun LiveTvPreferences.buildSettings(p: Preferences): LiveTvSettings {
    val d = LiveTvSettings()
    return LiveTvSettings(
        showInSidebar = p[Keys.showInSidebar] ?: d.showInSidebar,
        showChannelNames = p[Keys.showNames] ?: d.showChannelNames,
        twoLineChannelNames = p[Keys.twoLineNames] ?: d.twoLineChannelNames,
        detailedGuideRows = p[Keys.detailedRows] ?: d.detailedGuideRows,
        showChannelNumbers = p[Keys.showNumbers] ?: d.showChannelNumbers,
        markPlayingChannel = p[Keys.markPlaying] ?: d.markPlayingChannel,
        showChannelLogos = p[Keys.showLogos] ?: d.showChannelLogos,
        showPreview = p[Keys.showPreview] ?: d.showPreview,
        keepLiveOnHome = p[Keys.keepLiveOnHome] ?: d.keepLiveOnHome,
        previewHomeChannels = p[Keys.previewHomeChannels] ?: d.previewHomeChannels,
        muteHomePreview = p[Keys.muteHomePreview] ?: d.muteHomePreview,
        homePreviewMinutes = p[Keys.homePreviewMinutes] ?: d.homePreviewMinutes,
        showProgramDetails = p[Keys.showDetails] ?: d.showProgramDetails,
        showFavoritesGroup = p[Keys.showFavGroup] ?: d.showFavoritesGroup,
        showRecentGroup = p[Keys.showRecentGroup] ?: d.showRecentGroup,
        compactRows = p[Keys.compactRows] ?: d.compactRows,
        showProgramTimes = p[Keys.showProgramTimes] ?: d.showProgramTimes,
        showEpisodeNumbers = p[Keys.showEpisodeNumbers] ?: d.showEpisodeNumbers,
        guideSize = p[Keys.guideSize] ?: d.guideSize,
        epgOffsetMinutes = p[Keys.epgOffset] ?: d.epgOffsetMinutes,
        reverseZap = p[Keys.reverseZap] ?: d.reverseZap,
        zapMode = p[Keys.zapMode]?.let { runCatching { ZapMode.valueOf(it) }.getOrNull() } ?: d.zapMode,
        autoPlayLastChannel = p[Keys.autoPlayLast] ?: d.autoPlayLastChannel,
        rememberLastGroup = p[Keys.rememberGroup] ?: d.rememberLastGroup,
        // Older settings only have the "Open on last group" switch: on = Last group, off = Default group.
        openGroup = p[Keys.openGroup]?.let { runCatching { OpenGroup.valueOf(it) }.getOrNull() }
            ?: if (p[Keys.rememberGroup] ?: d.rememberLastGroup) OpenGroup.LAST else OpenGroup.DEFAULT,
        openFullscreenOnSelect = p[Keys.fullscreenOnSelect] ?: d.openFullscreenOnSelect,
        infoBannerSeconds = p[Keys.bannerSeconds] ?: d.infoBannerSeconds,
        playlistRefreshHours = p[Keys.playlistRefresh] ?: d.playlistRefreshHours,
        epgRefreshHours = p[Keys.epgRefresh] ?: d.epgRefreshHours,
        epgPastHours = p[Keys.epgPast] ?: d.epgPastHours,
        epgFutureDays = p[Keys.epgFuture] ?: d.epgFutureDays,
        // Until a choice is made in settings, follow the TV's own 12/24-hour setting.
        use24HourClock = (p[Keys.clock24] ?: android.text.format.DateFormat.is24HourFormat(context))
            .also { com.nuvio.tv.livetv.ui.LiveClock.use24h = it },
        autoReconnect = p[Keys.autoReconnect] ?: d.autoReconnect,
        autoBackupChannel = p[Keys.autoBackupChannel] ?: d.autoBackupChannel,
        hideStrayEntries = p[Keys.hideStrayEntries] ?: d.hideStrayEntries,
        catchupCache = p[Keys.catchupCache] ?: d.catchupCache,
        channelSort = p[Keys.channelSort]?.let { runCatching { ChannelSort.valueOf(it) }.getOrNull() } ?: d.channelSort,
        solidHighlight = p[Keys.solidHighlight] ?: d.solidHighlight,
        showInSearch = p[Keys.showInSearch] ?: d.showInSearch,
        guideSearchLive = p[Keys.guideSearchLive] ?: d.guideSearchLive,
        guideSearchCatalog = p[Keys.guideSearchCatalog] ?: d.guideSearchCatalog,
        guideSearchOnDemand = p[Keys.guideSearchOnDemand] ?: d.guideSearchOnDemand,
        onDemandSearchLive = p[Keys.vodSearchLive] ?: d.onDemandSearchLive,
        onDemandSearchCatalog = p[Keys.vodSearchCatalog] ?: d.onDemandSearchCatalog,
        onDemandSearchOnDemand = p[Keys.vodSearchOnDemand] ?: d.onDemandSearchOnDemand,
        showAllChannelsGroup = p[Keys.showAllGroup] ?: d.showAllChannelsGroup,
        resumeLastInPreview = p[Keys.resumeInPreview] ?: d.resumeLastInPreview,
        showGroupCounts = p[Keys.showGroupCounts] ?: d.showGroupCounts,
        groupIcons = p[Keys.groupIcons] ?: d.groupIcons,
        openLiveTvTab = p[Keys.openLiveTvTab] ?: d.openLiveTvTab,
        groupsOnHoldLeft = p[Keys.groupsOnHoldLeft] ?: d.groupsOnHoldLeft,
        smallHeader = p[Keys.smallHeader] ?: d.smallHeader,
        aspectMode = p[Keys.aspectMode] ?: d.aspectMode,
        groupDuplicateChannels = p[Keys.groupDuplicateChannels] ?: d.groupDuplicateChannels,
        guideFilterLanguage = p[Keys.guideFilterLanguage] ?: d.guideFilterLanguage,
        guideFilterIncludeUnknown = p[Keys.guideFilterIncludeUnknown] ?: d.guideFilterIncludeUnknown,
        guideFilterListings = p[Keys.guideFilterListings] ?: d.guideFilterListings,
        sequentialNumbers = p[Keys.sequentialNumbers] ?: d.sequentialNumbers,
        overlayMode = p[Keys.overlayMode] ?: d.overlayMode,
        overlayKeepOpen = p[Keys.overlayKeepOpen] ?: d.overlayKeepOpen,
        overlayShowDetails = p[Keys.overlayShowDetails] ?: d.overlayShowDetails,
        startOnLiveTv = p[Keys.startOnLiveTv] ?: d.startOnLiveTv,
        startPage = p[Keys.startPage] ?: d.startPage,
        openOn = p[Keys.openOn] ?: d.openOn,
        launcherCardShape = p[Keys.launcherCardShape] ?: d.launcherCardShape,
        logoSourcesOff = p[Keys.logoSourcesOff] ?: d.logoSourcesOff,
        catchupPreferHls = p[Keys.catchupPreferHls] ?: d.catchupPreferHls,
        catchupShiftMinutes = p[Keys.catchupShift] ?: d.catchupShiftMinutes,
        parentalPin = p[Keys.parentalPin] ?: d.parentalPin,
        lockAdultContent = p[Keys.lockAdultContent] ?: d.lockAdultContent,
        lockLogins = p[Keys.lockLogins] ?: d.lockLogins,
        showQualityBadges = p[Keys.showQualityBadges] ?: d.showQualityBadges,
        showFrameRate = p[Keys.showFrameRate] ?: d.showFrameRate,
        // Before the three choices it was on or off; on worked like "On start/stop".
        frameRateMode = p[Keys.frameRateMode] ?: if (p[Keys.matchFrameRate] == true) "START_STOP" else d.frameRateMode,
        matchResolution = p[Keys.matchResolution] ?: d.matchResolution,
        onDemandInSidebar = p[Keys.onDemandInSidebar] ?: d.onDemandInSidebar,
        // Missing on older setups: On, so "off" from before becomes "Off the menu only" (stream list and Search come back).
        onDemandEnabled = p[Keys.onDemandEnabled] ?: d.onDemandEnabled,
        recordingsInSidebar = p[Keys.recordingsInSidebar] ?: d.recordingsInSidebar,
        sideMenuOrder = p[Keys.sideMenuOrder] ?: d.sideMenuOrder,
        sideMenuHidden = p[Keys.sideMenuHidden] ?: d.sideMenuHidden,
        calendarInMenu = p[Keys.calendarInMenu] ?: d.calendarInMenu,
        sideMenuLine = p[Keys.sideMenuLine] ?: d.sideMenuLine,
        sideMenuNuTubeLine = p[Keys.sideMenuNuTubeLine] ?: d.sideMenuNuTubeLine,
        sideMenuFit = p[Keys.sideMenuFit] ?: d.sideMenuFit,
        calendarUpcomingRow = p[Keys.calendarUpcomingRow] ?: d.calendarUpcomingRow,
        calendarNewEpisodeCards = p[Keys.calendarNewEpisodeCards] ?: d.calendarNewEpisodeCards,
        calendarHideSpoilers = p[Keys.calendarHideSpoilers] ?: d.calendarHideSpoilers,
        calendarCountry = p[Keys.calendarCountry] ?: d.calendarCountry,
        calendarSkipNewsTalk = p[Keys.calendarSkipNewsTalk] ?: d.calendarSkipNewsTalk,
        calendarView = p[Keys.calendarView] ?: d.calendarView,
        calendarOkAction = p[Keys.calendarOkAction] ?: d.calendarOkAction,
        calendarHideWatched = p[Keys.calendarHideWatched] ?: d.calendarHideWatched,
        calendarSports = p[Keys.calendarSports] ?: d.calendarSports,
        onDemandInStreams = p[Keys.onDemandInStreams] ?: d.onDemandInStreams,
        onDemandStreamsPosition = p[Keys.onDemandStreamsPosition] ?: d.onDemandStreamsPosition,
        onDemandAutoPlay = p[Keys.onDemandAutoPlay] ?: d.onDemandAutoPlay,
        onDemandPlayDirect = p[Keys.onDemandPlayDirect] ?: d.onDemandPlayDirect,
        searchOrder = p[Keys.searchOrder] ?: d.searchOrder,
        searchPreview = p[Keys.searchPreview] ?: d.searchPreview,
        searchResultsView = p[Keys.searchResultsView] ?: d.searchResultsView,
        searchStartGuide = p[Keys.searchStartGuide] ?: d.searchStartGuide,
        searchStartOnDemand = p[Keys.searchStartOnDemand] ?: d.searchStartOnDemand,
        searchEverythingCatalog = p[Keys.searchEverythingCatalog] ?: d.searchEverythingCatalog,
        onDemandAddonPosters = p[Keys.onDemandAddonPosters] ?: d.onDemandAddonPosters,
        groupPlaylistHeadings = p[Keys.groupPlaylistHeadings] ?: d.groupPlaylistHeadings,
        nameRemovals = p[Keys.nameRemovals] ?: d.nameRemovals,
        cleanGroupNames = p[Keys.cleanGroupNames] ?: d.cleanGroupNames,
        cleanChannelNames = p[Keys.cleanChannelNames] ?: d.cleanChannelNames,
        cleanVodGroupNames = p[Keys.cleanVodGroupNames] ?: d.cleanVodGroupNames,
        developerTools = p[Keys.developerTools] ?: d.developerTools,
        browseByChannelName = p[Keys.browseByChannelName] ?: d.browseByChannelName,
        showPlaylistInInfo = p[Keys.showPlaylistInInfo] ?: d.showPlaylistInInfo,
        showNowLine = p[Keys.showNowLine] ?: d.showNowLine,
        modernInterface = p[Keys.modernInterface] ?: d.modernInterface,
        modernMotion = p[Keys.modernMotion] ?: d.modernMotion,
        modernCardGradient = p[Keys.modernCardGradient] ?: d.modernCardGradient,
        modernFullBar = p[Keys.modernFullBar] ?: d.modernFullBar,
        modernFlags = p[Keys.modernFlags] ?: d.modernFlags,
        // Guide Size was replaced by Interface size: a TV that never picked an Interface size
        // keeps the size it had picked for the guide.
        modernSize = p[Keys.modernSize] ?: when (p[Keys.guideSize]?.ifBlank { null } ?: if (p[Keys.compactRows] == true) "COMPACT" else "") {
            "COMPACT" -> "compact"
            "LARGE" -> "large"
            "XLARGE" -> "xlarge"
            else -> d.modernSize
        },
        audioPassthrough = p[Keys.audioPassthrough] ?: d.audioPassthrough,
        showPosters = p[Keys.showPosters] ?: d.showPosters,
        vodMergeDuplicates = p[Keys.vodMergeDuplicates] ?: d.vodMergeDuplicates,
        vodHideNonEnglish = p[Keys.vodHideNonEnglish] ?: d.vodHideNonEnglish,
        homeRowPlaylistNames = p[Keys.homeRowPlaylistNames] ?: d.homeRowPlaylistNames,
        vodDefaultSort = p[Keys.vodDefaultSort] ?: d.vodDefaultSort,
        recordingStorage = p[Keys.recordingStorage] ?: d.recordingStorage,
        recordingSpaceRule = p[Keys.recordingSpaceRule] ?: d.recordingSpaceRule,
        recordingKeepDays = p[Keys.recordingKeepDays] ?: d.recordingKeepDays,
        showCommercialSkip = p[Keys.showCommercialSkip] ?: d.showCommercialSkip,
        detectCommercials = p[Keys.detectCommercials] ?: d.detectCommercials,
        autoSkipCommercials = p[Keys.autoSkipCommercials] ?: d.autoSkipCommercials,
        recordingOptimization = p[Keys.recordingOptimization]?.takeIf { it == "HEVC" } ?: "OFF",
        recordPreMinutes = p[Keys.recordPre] ?: d.recordPreMinutes,
        recordPostMinutes = p[Keys.recordPost] ?: d.recordPostMinutes,
        // The row used to be on/off for the whole app. Turned off before (with no per-profile
        // choice saved yet): that was done from the main profile, so it stays off there only.
        homeRowEnabled = true,
        homeRowHiddenProfiles = p[Keys.homeRowHiddenProfiles]?.mapNotNull { it.toIntOrNull() }?.toSet()
            ?: if (p[Keys.homeRowEnabled] == false) setOf(1) else emptySet(),
        homeRowAboveContinueWatching = p[Keys.homeRowAboveContinueWatching] ?: d.homeRowAboveContinueWatching,
        homeRowSource = p[Keys.homeRowSource] ?: d.homeRowSource,
        homeRowTitle = p[Keys.homeRowTitle] ?: d.homeRowTitle,
        homeRowSort = p[Keys.homeRowSort] ?: d.homeRowSort,
        homeRowLimit = p[Keys.homeRowLimit] ?: d.homeRowLimit,
        homeRowHidePlaceholders = p[Keys.homeRowHidePlaceholders] ?: d.homeRowHidePlaceholders,
        homeRowOpensGuide = p[Keys.homeRowOpensGuide] ?: d.homeRowOpensGuide,
        homeRowShowNext = p[Keys.homeRowShowNext] ?: d.homeRowShowNext,
        homeRowCompact = p[Keys.homeRowCompact] ?: d.homeRowCompact,
        bufferSize = p[Keys.bufferSize] ?: d.bufferSize,
        adaptiveLiveBufferEnabled = p[Keys.adaptiveLiveBufferEnabled] ?: d.adaptiveLiveBufferEnabled,
        groupSort = p[Keys.groupSort] ?: d.groupSort,
        timeshiftEnabled = p[Keys.timeshiftEnabled] ?: d.timeshiftEnabled,
        timeshiftMinutes = p[Keys.timeshiftMinutes] ?: d.timeshiftMinutes,
        rewindAlways = p[Keys.rewindAlways] ?: d.rewindAlways,
        captionsByDefault = p[Keys.captionsByDefault] ?: d.captionsByDefault,
        subtitleAppearance = LiveSubtitleAppearance(
            sizePercent = p[Keys.subtitleSizePercent] ?: d.subtitleAppearance.sizePercent,
            verticalOffsetPercent = p[Keys.subtitleVerticalOffsetPercent] ?: d.subtitleAppearance.verticalOffsetPercent
        ).clamped(),
        clockMode = p[Keys.clockMode] ?: d.clockMode,
        clockPosition = p[Keys.clockPosition] ?: d.clockPosition,
        clockSize = p[Keys.clockSize] ?: d.clockSize,
        clockOpacity = p[Keys.clockOpacity] ?: d.clockOpacity,
        clockBackground = p[Keys.clockBackground] ?: d.clockBackground,
        panelBackground = p[Keys.panelBackground] ?: d.panelBackground,
        guideInfoBackground = p[Keys.guideInfoBackground] ?: d.guideInfoBackground,
        guideBackdrop = p[Keys.guideBackdrop] ?: d.guideBackdrop,
        recentInPanel = p[Keys.recentInPanel] ?: d.recentInPanel,
        // Before the choice existed it was an on / off switch for Recent.
        panelRow = p[Keys.panelRow] ?: if (p[Keys.recentInPanel] == false) "OFF" else d.panelRow,
        panelRowLists = p[Keys.panelRowLists] ?: d.panelRowLists,
        panelRowLast = p[Keys.panelRowLast] ?: d.panelRowLast,
        panelRowOpens = p[Keys.panelRowOpens] ?: d.panelRowOpens,
        backupGroupBy = p[Keys.backupGroupBy] ?: d.backupGroupBy,
        backupSourceOrder = p[Keys.backupSourceOrder] ?: d.backupSourceOrder,
        backupQualityOrder = p[Keys.backupQualityOrder] ?: d.backupQualityOrder,
        backupGroupOrder = p[Keys.backupGroupOrder] ?: d.backupGroupOrder,
        simpleLiveTv = p[Keys.simpleLiveTv] ?: d.simpleLiveTv,
        channelSurf = p[Keys.channelSurf] ?: d.channelSurf,
        barHidden = p[Keys.barHidden] ?: d.barHidden,
        guideInfoHidden = p[Keys.guideInfoHidden] ?: d.guideInfoHidden,
        launcherRows = p[Keys.launcherRows] ?: d.launcherRows,
        showImportProgress = p[Keys.showImportProgress] ?: d.showImportProgress
    )
}
fun LiveTvPreferences.setGuideIdAliases(aliases: Map<String, String>) { guideIdAliases.value = aliases }
internal fun LiveTvPreferences.buildUserState(p: Preferences, d: Preferences): LiveUserState =
    LiveUserState(
        hiddenChannels = p[Keys.hiddenChannels] ?: emptySet(),
        hiddenGroups = p[Keys.hiddenGroups] ?: emptySet(),
        hiddenPlaylists = p[Keys.hiddenPlaylists] ?: emptySet(),
        favorites = decodeStringList(p[Keys.favorites]),
        recent = decodeStringList(p[Keys.recent]),
        recentGroups = decodeStringMap(p[Keys.recentGroups]),
        lastChannelKey = p[Keys.lastChannel],
        previousChannelKey = p[Keys.previousChannel],
        // Older versions could remember Search without its query. Use the normal opening group instead.
        lastGroupId = p[Keys.lastGroup]?.takeUnless { it == ChannelGroup.SEARCH },
        channelNames = decodeStringMap(p[Keys.channelNames]),
        channelLogos = decodeStringMap(p[Keys.channelLogos]),
        channelNumbers = decodeStringMap(p[Keys.channelNumbers]).mapNotNull { (k, v) -> v.toIntOrNull()?.let { k to it } }.toMap(),
        groupNames = decodeStringMap(p[Keys.groupNames]),
        groupOrder = decodeStringList(p[Keys.groupOrder]),
        customGroups = decodeCustomGroups(p[Keys.customGroups]),
        epgOverrides = decodeStringMap(p[Keys.epgOverrides]).mapNotNull { (k, v) ->
            val parts = v.split(EPG_SEP, limit = 2)
            if (parts.size == 2) k to com.nuvio.tv.livetv.model.EpgAssignment(parts[0], parts[1]) else null
        }.toMap(),
        channelOrder = decodeListMap(p[Keys.channelOrder]),
        channelCopies = decodeListMap(p[Keys.channelCopies]),
        lockedGroups = p[Keys.lockedGroups] ?: emptySet(),
        favoriteGroups = p[Keys.favoriteGroups] ?: emptySet(),
        ownOrderLists = p[Keys.ownOrderLists] ?: emptySet(),
        reminders = decodeReminders(p[Keys.reminders]),
        channelQuality = decodeStringMap(d[Keys.channelQuality] ?: p[Keys.channelQuality]),
        channelAudio = decodeStringMap(p[Keys.channelAudio]),
        channelCaptions = decodeStringMap(p[Keys.channelCaptions]),
        vodHiddenCategories = p[Keys.vodHiddenCategories] ?: emptySet(),
        vodGroupOrder = decodeStringList(p[Keys.vodGroupOrder]),
        vodGroupNames = decodeStringMap(p[Keys.vodGroupNames]),
        vodSorts = decodeStringMap(p[Keys.vodSorts]),
        vodPlaylist = p[Keys.vodPlaylist]?.takeIf { it.isNotBlank() },
        vodTidy = p[Keys.vodTidy] == "1",
        vodTidyHidden = p[Keys.vodTidyHidden] ?: emptySet(),
        vodHiddenHome = p[Keys.vodHiddenHome] ?: emptySet()
    )
