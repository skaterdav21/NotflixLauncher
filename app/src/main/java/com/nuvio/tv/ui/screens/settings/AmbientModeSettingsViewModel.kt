package com.nuvio.tv.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.AmbientModeDataStore
import com.nuvio.tv.data.mediaserver.ServerCatalog
import com.nuvio.tv.domain.model.AmbientModeSettings
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.screens.ambient.AmbientCatalog
import com.nuvio.tv.ui.screens.ambient.AmbientPhotoAlbum
import com.nuvio.tv.ui.screens.ambient.AmbientPhotos
import com.nuvio.tv.ui.screens.ambient.ambientCatalogs
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AmbientModeSettingsUiState(
    val settings: AmbientModeSettings = AmbientModeSettings(),
    val catalogs: List<AmbientCatalog> = emptyList(),
    /** Null until the device has been searched. */
    val albums: List<AmbientPhotoAlbum>? = null
)

@HiltViewModel
class AmbientModeSettingsViewModel @Inject constructor(
    private val dataStore: AmbientModeDataStore,
    private val photos: AmbientPhotos,
    addonRepository: AddonRepository,
    serverCatalog: ServerCatalog
) : ViewModel() {

    private val albums = MutableStateFlow<List<AmbientPhotoAlbum>?>(null)

    val uiState: StateFlow<AmbientModeSettingsUiState> = combine(
        dataStore.settings,
        combine(
            addonRepository.getInstalledAddons(),
            serverCatalog.addons
        ) { installed, serverAddons ->
            (installed.enabledAddons() + serverAddons).ambientCatalogs()
        },
        albums
    ) { settings, catalogs, albums ->
        AmbientModeSettingsUiState(settings = settings, catalogs = catalogs, albums = albums)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AmbientModeSettingsUiState())

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch { dataStore.setEnabled(enabled) }
    }

    fun setTimeoutMinutes(minutes: Int) {
        viewModelScope.launch { dataStore.setTimeoutMinutes(minutes) }
    }

    fun setShowDuringMusic(enabled: Boolean) {
        viewModelScope.launch { dataStore.setShowDuringMusic(enabled) }
    }

    fun setUsePhotos(enabled: Boolean) {
        viewModelScope.launch { dataStore.setUsePhotos(enabled) }
    }

    fun setPhotoAlbum(albumId: String?) {
        viewModelScope.launch { dataStore.setPhotoAlbum(albumId) }
    }

    fun loadAlbums() {
        viewModelScope.launch { albums.value = photos.albums() }
    }

    fun setCatalogKeys(keys: List<String>) {
        viewModelScope.launch { dataStore.setCatalogKeys(keys) }
    }
}
