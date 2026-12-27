package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nuvio.tv.livetv.model.matchFrameRate
import com.nuvio.tv.livetv.model.LiveTvSettings
import com.nuvio.tv.livetv.model.OpenGroup
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.nuvio.tv.livetv.data.LiveTvPreferences.Keys
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.model.GuideChannelFilters
import com.nuvio.tv.livetv.model.GuideListings
import kotlinx.coroutines.flow.onEach

// Each Nuvio profile has its own followed and hidden shows, and a profile starts with none.
// The first profile keeps the original keys; the others use the same names with "_p<id>".
internal fun LiveTvPreferences.mineOrShared(p: Preferences, key: Preferences.Key<String>, id: Int): String =
    p[my(key, id, groupsOf(p))] ?: ""
internal suspend fun LiveTvPreferences.editMine(key: Preferences.Key<String>, transform: (String) -> String) {
    val me = currentProfile
    store.edit { it[my(key, me)] = transform(mineOrShared(it, key, me)) }
}
suspend fun LiveTvPreferences.editCalendarFollows(transform: (String) -> String) = editMine(Keys.calendarFollows, transform)
suspend fun LiveTvPreferences.editCalendarHiddenShows(transform: (String) -> String) = editMine(Keys.calendarHiddenShows, transform)
suspend fun LiveTvPreferences.editCalendarChannelPicks(transform: (String) -> String) {
    store.edit { it[Keys.calendarChannelPicks] = transform(it[Keys.calendarChannelPicks] ?: "") }
}
suspend fun LiveTvPreferences.editTitleMatchFixes(transform: (String) -> String) {
    store.edit { it[Keys.titleMatchFixes] = transform(it[Keys.titleMatchFixes] ?: "") }
}
suspend fun LiveTvPreferences.editRecordingWatched(transform: (String) -> String) {
    store.edit {
        val before = it[Keys.recordingWatched] ?: ""
        val after = transform(before)
        if (after != before) it[Keys.recordingWatched] = after
    }
}
suspend fun LiveTvPreferences.editCalendarPlans(transform: (String) -> String) {
    store.edit { it[Keys.calendarPlans] = transform(it[Keys.calendarPlans] ?: "") }
}
/** Saves [json] as profile [profileId]'s channels (the profile they were made in, even if another is showing by now). */
suspend fun LiveTvPreferences.saveListChannelDefs(profileId: Int, json: String) {
    store.edit { it[my(Keys.listChannels, profileId)] = json }
}

// ---------- settings ----------
internal fun LiveTvPreferences.writeSettings(p: MutablePreferences, s: LiveTvSettings) {
    // Sidebar choices belong to the profile in use (matched profiles: their group's
    // one copy). Every other setting stays shared, exactly as before. A menu choice is only
    // written to a profile's own copy when it changed, so saving some other setting never
    // freezes today's menu into that profile or touches another profile's menu.
    val menuOwner = groupsOf(p).owner(currentProfile)
    val seenMenu = buildSettings(withMyMenu(p.toPreferences(), currentProfile))
    fun putMenuBool(k: Preferences.Key<Boolean>, v: Boolean, seen: Boolean) {
        if (menuOwner <= 1) p[k] = v else if (v != seen) p[own(k, menuOwner)] = v
    }
    fun putMenuString(k: Preferences.Key<String>, v: String, seen: String) {
        if (menuOwner <= 1) p[k] = v else if (v != seen) p[own(k, menuOwner)] = v
    }
    putMenuBool(Keys.showInSidebar, s.showInSidebar, seenMenu.showInSidebar)
    p[Keys.showNames] = s.showChannelNames
    p[Keys.twoLineNames] = s.twoLineChannelNames
    p[Keys.detailedRows] = s.detailedGuideRows
    p[Keys.showNumbers] = s.showChannelNumbers
    p[Keys.markPlaying] = s.markPlayingChannel
    p[Keys.showLogos] = s.showChannelLogos
    p[Keys.showPreview] = s.showPreview
    p[Keys.keepLiveOnHome] = s.keepLiveOnHome
    p[Keys.previewHomeChannels] = s.previewHomeChannels
    p[Keys.muteHomePreview] = s.muteHomePreview
    p[Keys.homePreviewMinutes] = s.homePreviewMinutes
    p[Keys.showDetails] = s.showProgramDetails
    p[Keys.showFavGroup] = s.showFavoritesGroup
    p[Keys.showRecentGroup] = s.showRecentGroup
    p[Keys.compactRows] = s.compactRows
    p[Keys.showProgramTimes] = s.showProgramTimes
    p[Keys.showEpisodeNumbers] = s.showEpisodeNumbers
    p[Keys.guideSize] = s.guideSize
    p[Keys.epgOffset] = s.epgOffsetMinutes
    p[Keys.reverseZap] = s.reverseZap
    p[Keys.zapMode] = s.zapMode.name
    p[Keys.autoPlayLast] = s.autoPlayLastChannel
    p[Keys.rememberGroup] = s.openGroup == OpenGroup.LAST
    p[Keys.openGroup] = s.openGroup.name
    p[Keys.fullscreenOnSelect] = s.openFullscreenOnSelect
    p[Keys.bannerSeconds] = s.infoBannerSeconds
    p[Keys.playlistRefresh] = s.playlistRefreshHours
    p[Keys.epgRefresh] = s.epgRefreshHours
    p[Keys.epgPast] = s.epgPastHours
    p[Keys.epgFuture] = s.epgFutureDays
    p[Keys.clock24] = s.use24HourClock
    p[Keys.autoReconnect] = s.autoReconnect
    p[Keys.autoBackupChannel] = s.autoBackupChannel
    p[Keys.hideStrayEntries] = s.hideStrayEntries
    p[Keys.catchupCache] = s.catchupCache
    p[Keys.channelSort] = s.channelSort.name
    p[Keys.solidHighlight] = s.solidHighlight
    p[Keys.showInSearch] = s.showInSearch
    p[Keys.guideSearchLive] = s.guideSearchLive
    p[Keys.guideSearchCatalog] = s.guideSearchCatalog
    p[Keys.guideSearchOnDemand] = s.guideSearchOnDemand
    p[Keys.vodSearchLive] = s.onDemandSearchLive
    p[Keys.vodSearchCatalog] = s.onDemandSearchCatalog
    p[Keys.vodSearchOnDemand] = s.onDemandSearchOnDemand
    p[Keys.showAllGroup] = s.showAllChannelsGroup
    p[Keys.resumeInPreview] = s.resumeLastInPreview
    p[Keys.showGroupCounts] = s.showGroupCounts
    p[Keys.groupIcons] = s.groupIcons
    p[Keys.openLiveTvTab] = s.openLiveTvTab
    p[Keys.groupsOnHoldLeft] = s.groupsOnHoldLeft
    p[Keys.smallHeader] = s.smallHeader
    p[Keys.aspectMode] = s.aspectMode
    p[Keys.groupDuplicateChannels] = s.groupDuplicateChannels
    p[Keys.guideFilterLanguage] = s.guideFilterLanguage
    p[Keys.guideFilterIncludeUnknown] = s.guideFilterIncludeUnknown
    p[Keys.guideFilterListings] = s.guideFilterListings
    p[Keys.sequentialNumbers] = s.sequentialNumbers
    p[Keys.overlayMode] = s.overlayMode
    p[Keys.overlayKeepOpen] = s.overlayKeepOpen
    p[Keys.overlayShowDetails] = s.overlayShowDetails
    p[Keys.startOnLiveTv] = s.startOnLiveTv
    p[Keys.startPage] = s.startPage
    putMenuString(Keys.openOn, s.openOn, seenMenu.openOn)
    p[Keys.launcherCardShape] = s.launcherCardShape
    p[Keys.logoSourcesOff] = s.logoSourcesOff
    p[Keys.catchupPreferHls] = s.catchupPreferHls
    p[Keys.catchupShift] = s.catchupShiftMinutes
    p[Keys.parentalPin] = s.parentalPin
    p[Keys.lockAdultContent] = s.lockAdultContent
    p[Keys.lockLogins] = s.lockLogins
    p[Keys.showQualityBadges] = s.showQualityBadges
    p[Keys.showFrameRate] = s.showFrameRate
    p[Keys.frameRateMode] = s.frameRateMode
    p[Keys.matchResolution] = s.matchResolution
    p[Keys.matchFrameRate] = s.matchFrameRate
    putMenuBool(Keys.onDemandInSidebar, s.onDemandInSidebar, seenMenu.onDemandInSidebar)
    putMenuBool(Keys.onDemandEnabled, s.onDemandEnabled, seenMenu.onDemandEnabled)
    putMenuBool(Keys.recordingsInSidebar, s.recordingsInSidebar, seenMenu.recordingsInSidebar)
    putMenuString(Keys.sideMenuOrder, s.sideMenuOrder, seenMenu.sideMenuOrder)
    putMenuString(Keys.sideMenuHidden, s.sideMenuHidden, seenMenu.sideMenuHidden)
    putMenuBool(Keys.calendarInMenu, s.calendarInMenu, seenMenu.calendarInMenu)
    putMenuBool(Keys.sideMenuLine, s.sideMenuLine, seenMenu.sideMenuLine)
    putMenuBool(Keys.sideMenuNuTubeLine, s.sideMenuNuTubeLine, seenMenu.sideMenuNuTubeLine)
    putMenuBool(Keys.sideMenuFit, s.sideMenuFit, seenMenu.sideMenuFit)
    p[Keys.calendarUpcomingRow] = s.calendarUpcomingRow
    p[Keys.calendarNewEpisodeCards] = s.calendarNewEpisodeCards
    p[Keys.calendarHideSpoilers] = s.calendarHideSpoilers
    p[Keys.calendarCountry] = s.calendarCountry
    p[Keys.calendarSkipNewsTalk] = s.calendarSkipNewsTalk
    p[Keys.calendarView] = s.calendarView
    p[Keys.calendarOkAction] = s.calendarOkAction
    p[Keys.calendarHideWatched] = s.calendarHideWatched
    p[Keys.calendarSports] = s.calendarSports
    p[Keys.onDemandInStreams] = s.onDemandInStreams
    p[Keys.onDemandStreamsPosition] = s.onDemandStreamsPosition
    p[Keys.onDemandAutoPlay] = s.onDemandAutoPlay
    p[Keys.onDemandPlayDirect] = s.onDemandPlayDirect
    p[Keys.searchOrder] = s.searchOrder
    p[Keys.searchPreview] = s.searchPreview
    p[Keys.searchResultsView] = s.searchResultsView
    p[Keys.searchStartGuide] = s.searchStartGuide
    p[Keys.searchStartOnDemand] = s.searchStartOnDemand
    p[Keys.searchEverythingCatalog] = s.searchEverythingCatalog
    p[Keys.onDemandAddonPosters] = s.onDemandAddonPosters
    p[Keys.groupPlaylistHeadings] = s.groupPlaylistHeadings
    p[Keys.nameRemovals] = s.nameRemovals
    p[Keys.cleanGroupNames] = s.cleanGroupNames
    p[Keys.cleanChannelNames] = s.cleanChannelNames
    p[Keys.cleanVodGroupNames] = s.cleanVodGroupNames
    p[Keys.developerTools] = s.developerTools
    p[Keys.browseByChannelName] = s.browseByChannelName
    p[Keys.showPlaylistInInfo] = s.showPlaylistInInfo
    p[Keys.showNowLine] = s.showNowLine
    p[Keys.modernInterface] = s.modernInterface
    p[Keys.modernMotion] = s.modernMotion
    p[Keys.modernCardGradient] = s.modernCardGradient
    p[Keys.modernFullBar] = s.modernFullBar
    p[Keys.modernFlags] = s.modernFlags
    p[Keys.modernSize] = s.modernSize
    p[Keys.audioPassthrough] = s.audioPassthrough
    p[Keys.showPosters] = s.showPosters
    p[Keys.vodMergeDuplicates] = s.vodMergeDuplicates
    p[Keys.vodHideNonEnglish] = s.vodHideNonEnglish
    p[Keys.homeRowPlaylistNames] = s.homeRowPlaylistNames
    p[Keys.vodDefaultSort] = s.vodDefaultSort
    p[Keys.recordingStorage] = s.recordingStorage
    p[Keys.recordingSpaceRule] = s.recordingSpaceRule
    p[Keys.recordingKeepDays] = s.recordingKeepDays
    p[Keys.showCommercialSkip] = s.showCommercialSkip
    p[Keys.detectCommercials] = s.detectCommercials
    p[Keys.autoSkipCommercials] = s.autoSkipCommercials
    p[Keys.recordingOptimization] = if (s.recordingOptimization == "HEVC") "HEVC" else "OFF"
    p[Keys.recordPre] = s.recordPreMinutes
    p[Keys.recordPost] = s.recordPostMinutes
    p[Keys.homeRowEnabled] = s.homeRowEnabled
    p[Keys.homeRowHiddenProfiles] = s.homeRowHiddenProfiles.map { it.toString() }.toSet()
    // Matched profiles show or hide the Live TV home row together.
    groupsOf(p).groupOf(currentProfile)?.let { group -> followHomeRow(p, currentProfile, group - currentProfile) }
    p[Keys.homeRowAboveContinueWatching] = s.homeRowAboveContinueWatching
    p[Keys.homeRowSource] = s.homeRowSource
    p[Keys.homeRowTitle] = s.homeRowTitle
    p[Keys.homeRowSort] = s.homeRowSort
    p[Keys.homeRowLimit] = s.homeRowLimit
    p[Keys.homeRowHidePlaceholders] = s.homeRowHidePlaceholders
    p[Keys.homeRowOpensGuide] = s.homeRowOpensGuide
    p[Keys.homeRowShowNext] = s.homeRowShowNext
    p[Keys.homeRowCompact] = s.homeRowCompact
    p[Keys.bufferSize] = s.bufferSize
    p[Keys.adaptiveLiveBufferEnabled] = s.adaptiveLiveBufferEnabled
    p[Keys.groupSort] = s.groupSort
    p[Keys.timeshiftEnabled] = s.timeshiftEnabled
    p[Keys.timeshiftMinutes] = s.timeshiftMinutes
    p[Keys.rewindAlways] = s.rewindAlways
    p[Keys.captionsByDefault] = s.captionsByDefault
    val subtitleAppearance = s.subtitleAppearance.clamped()
    p[Keys.subtitleSizePercent] = subtitleAppearance.sizePercent
    p[Keys.subtitleVerticalOffsetPercent] = subtitleAppearance.verticalOffsetPercent
    p[Keys.clockMode] = s.clockMode
    p[Keys.clockPosition] = s.clockPosition
    p[Keys.clockSize] = s.clockSize
    p[Keys.clockOpacity] = s.clockOpacity
    p[Keys.clockBackground] = s.clockBackground
    p[Keys.panelBackground] = s.panelBackground
    p[Keys.guideInfoBackground] = s.guideInfoBackground
    p[Keys.guideBackdrop] = s.guideBackdrop
    p[Keys.recentInPanel] = s.recentInPanel
    p[Keys.panelRow] = s.panelRow
    p[Keys.panelRowLists] = s.panelRowLists
    p[Keys.panelRowLast] = s.panelRowLast
    p[Keys.panelRowOpens] = s.panelRowOpens
    p[Keys.backupGroupBy] = s.backupGroupBy
    p[Keys.backupSourceOrder] = s.backupSourceOrder
    p[Keys.backupQualityOrder] = s.backupQualityOrder
    p[Keys.backupGroupOrder] = s.backupGroupOrder
    p[Keys.simpleLiveTv] = s.simpleLiveTv
    p[Keys.channelSurf] = s.channelSurf
    p[Keys.barHidden] = s.barHidden
    p[Keys.guideInfoHidden] = s.guideInfoHidden
    p[Keys.launcherRows] = s.launcherRows
    p[Keys.showImportProgress] = s.showImportProgress
}

// ---------- channel management ----------
