package com.nuvio.tv.ui.screens.home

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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val MAX_HERO_SLIDES = 10
private const val STALE_AFTER_MS = 30L * 60_000L

/** Feeds the Home hero landing (HeroLanding.kt): the setting, and the same titles the standby screen shows. */
@HiltViewModel
class HeroLandingViewModel @Inject constructor(
    @Suppress("UNUSED_PARAMETER") layoutPreferenceDataStore: LayoutPreferenceDataStore,
    private val ambientDataStore: AmbientModeDataStore,
    private val loader: AmbientSlideLoader
) : ViewModel() {

    // Switched off for the beta: not ready yet. The saved setting is ignored so it can't be on by accident;
    // to bring the feature back, read layoutPreferenceDataStore.modernHeroLandingEnabled here and restore the
    // switch in LayoutHomeSettings.kt.
    val enabled: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    private val _slides = MutableStateFlow<List<AmbientSlide>>(emptyList())
    val slides: StateFlow<List<AmbientSlide>> = _slides.asStateFlow()

    private var loadedAt = 0L

    /** Where Home was left (kept while Home is on the back stack): coming back from a title lands there. */
    var landing = true
    var slideIndex = 0

    init {
        viewModelScope.launch {
            enabled.filter { it }.collectLatest { load() }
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
        if (loaded.isEmpty()) return
        _slides.value = loaded.take(MAX_HERO_SLIDES)
        loadedAt = SystemClock.elapsedRealtime()
    }
}
