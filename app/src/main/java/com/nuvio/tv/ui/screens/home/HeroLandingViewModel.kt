package com.nuvio.tv.ui.screens.home

import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.AmbientModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.screens.ambient.AmbientSlideLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val MAX_HERO_SLIDES = 10
/** Home stops waiting for the hero after this, and opens on its rows. */
private const val LONGEST_WAIT_MS = 10_000L
private const val STALE_AFTER_MS = 30L * 60_000L

/** Feeds the Home hero landing (HeroLanding.kt): the setting, and the same titles the standby screen shows. */
@HiltViewModel
class HeroLandingViewModel @Inject constructor(
    layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val ambientDataStore: AmbientModeDataStore,
    private val loader: AmbientSlideLoader
) : ViewModel() {

    /** Settings › Layout › Full Hero Carousel. */
    val enabled: StateFlow<Boolean> = layoutPreferenceDataStore.modernHeroLandingEnabled
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _slides = MutableStateFlow<List<AmbientSlide>>(emptyList())
    val slides: StateFlow<List<AmbientSlide>> = _slides.asStateFlow()

    private val _settled = MutableStateFlow(false)
    /** Whether Home opens on the hero is known: its titles are here, or there are none to wait for. Until then the rows wait too. */
    val settled: StateFlow<Boolean> = _settled.asStateFlow()

    private val pictured = MutableStateFlow(false)
    /** The hero can be shown whole: its first picture is on screen, or there is nothing to wait for. */
    val ready: StateFlow<Boolean> = combine(settled, slides, pictured) { settled, slides, pictured -> settled && (slides.isEmpty() || pictured) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun onPictureShown() { pictured.value = true }

    private var loadedAt = 0L

    /** The last press of Home that was acted on. */
    var topHandled = 0

    /** Where Home was left (kept while Home is on the back stack): coming back from a title lands there. */
    var landing = true
    var slideIndex = 0

    /** Kept too, so coming back doesn't draw a frame with the hero's text in the wrong place. */
    internal val peek = HeroPeek()

    init {
        viewModelScope.launch {
            if (layoutPreferenceDataStore.modernHeroLandingEnabled.first()) delay(LONGEST_WAIT_MS)
            _settled.value = true
            pictured.value = true
        }
        viewModelScope.launch {
            enabled.filter { it }.collectLatest { load() }
        }
        viewModelScope.launch {
            layoutPreferenceDataStore.heroLandingCentredRowEnabled.collect { peek.centresShortRow = it }
        }
    }

    /** Home came on screen again: look for new titles once the list is half an hour old. */
    fun refreshIfStale() {
        if (!enabled.value) return
        if (_slides.value.isNotEmpty() && SystemClock.elapsedRealtime() - loadedAt < STALE_AFTER_MS) return
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val keys = ambientDataStore.settings.first().catalogKeys
        val loaded = try {
            loader.load(keys)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        if (loaded.isEmpty()) {
            _settled.value = true
            return
        }
        _slides.value = loaded.take(MAX_HERO_SLIDES)
        _settled.value = true
        loadedAt = SystemClock.elapsedRealtime()
    }
}
