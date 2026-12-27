package com.nuvio.tv.livetv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.sync.HomeCatalogSettingsSyncService
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.livetv.ui.RowGroupOption
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import com.nuvio.tv.livetv.model.LiveTvSettings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Reorder Home Catalogs: adding, changing and removing Live TV and Sports rows, and what the
 * Add a row picker lists (your groups, each playlist's groups, sports and leagues).
 */
@HiltViewModel
class HomeRowsSetupViewModel @Inject constructor(
    private val homeRows: HomeLiveRows,
    private val layoutPrefs: LayoutPreferenceDataStore,
    private val syncService: HomeCatalogSettingsSyncService,
    choices: HomeRowChoices,
    private val prefs: com.nuvio.tv.livetv.data.LiveTvPreferences,
    private val profiles: com.nuvio.tv.core.profile.ProfileManager
) : ViewModel() {

    /** Rows from a playlist's group or category are named with the playlist (a switch in Reorder Home Catalogs). */
    val playlistNames: StateFlow<Boolean> = prefs.settings.map { it.homeRowPlaylistNames }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    fun setPlaylistNames(on: Boolean) {
        viewModelScope.launch { prefs.updateSettings { it.copy(homeRowPlaylistNames = on) } }
    }

    /** The Live TV row built into Home (tucked above the top row): its settings, and whether this profile shows it. */
    val liveSettings: StateFlow<LiveTvSettings> = prefs.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, LiveTvSettings())
    val liveRowShown: StateFlow<Boolean> = combine(prefs.settings, profiles.activeProfileId) { s, id -> id !in s.homeRowHiddenProfiles }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)
    /** Your own channel groups, as id and name. */
    val customGroups: StateFlow<List<Pair<String, String>>> = prefs.userState.map { u -> u.customGroups.map { it.id to it.name } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun updateLive(change: (LiveTvSettings) -> LiveTvSettings) {
        viewModelScope.launch { prefs.updateSettings(change) }
    }

    fun toggleLiveRow() {
        val id = profiles.activeProfileId.value
        updateLive { it.copy(homeRowHiddenProfiles = if (id in it.homeRowHiddenProfiles) it.homeRowHiddenProfiles - id else it.homeRowHiddenProfiles + id) }
    }

    val rows: StateFlow<List<HomeLiveRow>> = homeRows.rows
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val names: StateFlow<Map<String, String>> = homeRows.names
    /** Rows left off Home for now, having nothing to show (Reorder Home Catalogs says so). */
    val emptyRowIds: StateFlow<Set<String>> = homeRows.emptyRowIds

    /** Your own groups, then each playlist's groups (with the playlist's name and how many channels). */
    val groups: StateFlow<List<RowGroupOption>> = choices.groups
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val favoritesCount: StateFlow<Int> = choices.favoritesCount
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Each sport, then each league, as the Sports page shows them (your region first). */
    val sportsChoices: StateFlow<List<SportsRowChoice>> = choices.sportsChoices
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * On Demand: each playlist's movie groups, then its series groups (your names, your order;
     * hidden and locked groups aren't listed).
     */
    val vodGroups: StateFlow<List<VodRowChoice>> = choices.vodGroups
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Adds [row] at the top of Home (where you'll see it), ready to be moved. */
    fun add(row: HomeLiveRow) {
        viewModelScope.launch {
            homeRows.add(row)
            val order = layoutPrefs.homeCatalogOrderKeys.first()
            layoutPrefs.setHomeCatalogOrderKeys(listOf(row.key) + order.filterNot { it == row.key })
            syncService.triggerPush()
        }
    }

    fun update(row: HomeLiveRow) {
        viewModelScope.launch { homeRows.update(row) }
    }

    /** Takes the row off Home for good (and out of the row order). */
    fun remove(row: HomeLiveRow) {
        viewModelScope.launch {
            homeRows.remove(row.id)
            val order = layoutPrefs.homeCatalogOrderKeys.first()
            if (row.key in order) layoutPrefs.setHomeCatalogOrderKeys(order.filterNot { it == row.key })
            val disabled = layoutPrefs.disabledHomeCatalogKeys.first()
            if (row.key in disabled) layoutPrefs.setDisabledHomeCatalogKeys(disabled.filterNot { it == row.key })
            syncService.triggerPush()
        }
    }
}
