package com.nuvio.tv.ui.screens.ambient

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.AmbientModeDataStore
import com.nuvio.tv.domain.model.AmbientModeSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val PRELOAD_DELAY_MS = 20_000L
private const val REFRESH_INTERVAL_MS = 30L * 60_000L

/** What the slides are made from: new slides are needed when it changes. */
private data class AmbientSource(val catalogKeys: List<String>, val usePhotos: Boolean, val photoAlbumId: String?)

private fun AmbientModeSettings.source() = AmbientSource(catalogKeys, usePhotos, photoAlbumId)

@HiltViewModel
class AmbientModeViewModel @Inject constructor(
    dataStore: AmbientModeDataStore,
    private val loader: AmbientSlideLoader,
    private val photos: AmbientPhotos
) : ViewModel() {

    val settings: StateFlow<AmbientModeSettings> = dataStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AmbientModeSettings())

    private val _slides = MutableStateFlow<List<AmbientSlide>>(emptyList())
    val slides: StateFlow<List<AmbientSlide>> = _slides.asStateFlow()

    private var loadJob: Job? = null
    private var loadingSource: AmbientSource? = null
    private var loadedSource: AmbientSource? = null
    private var loadedAt = 0L

    init {
        viewModelScope.launch {
            settings
                .filter { it.enabled }
                .map { it.source() }
                .distinctUntilChanged()
                .collectLatest { source ->
                    delay(PRELOAD_DELAY_MS)
                    refresh(source)
                }
        }
    }

    fun onShown() {
        val source = settings.value.source()
        val stale = SystemClock.elapsedRealtime() - loadedAt > REFRESH_INTERVAL_MS
        // Photos are re-read every time: it is quick, and a USB drive may have come or gone.
        if (source != loadedSource || source.usePhotos || stale || _slides.value.isEmpty()) {
            refresh(source)
        } else {
            _slides.value = _slides.value.shuffled()
        }
    }

    private fun refresh(source: AmbientSource) {
        if (loadJob?.isActive == true && loadingSource == source) return
        loadJob?.cancel()
        loadingSource = source
        loadJob = viewModelScope.launch {
            val slides = try {
                load(source)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            if (slides.isNotEmpty() || source != loadedSource) {
                _slides.value = slides
            }
            loadedSource = source
            loadedAt = SystemClock.elapsedRealtime()
        }
    }

    /** Without any photos to show (none found, drive unplugged, permission taken away) the catalogs fill in. */
    private suspend fun load(source: AmbientSource): List<AmbientSlide> {
        val photoSlides = if (source.usePhotos) photos.slides(source.photoAlbumId) else emptyList()
        return photoSlides.ifEmpty { loader.load(source.catalogKeys) }
    }
}
