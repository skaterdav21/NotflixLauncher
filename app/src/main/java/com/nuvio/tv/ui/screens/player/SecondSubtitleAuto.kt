package com.nuvio.tv.ui.screens.player

import android.util.Log
import com.nuvio.tv.data.local.InternalPlayerEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Fork: Settings -> Subtitles -> Second Subtitle -> Show Automatically (ours; Nuvio One only picks it by hand).
 * Once a video's add-on subtitles have loaded and the main subtitle has settled, turns on the second subtitle in the
 * chosen language. Once per subtitle list, so turning it off by hand keeps it off for that video.
 */
internal fun PlayerRuntimeController.watchSecondSubtitleAuto() {
    scope.launch {
        combine(
            _uiState.map { Triple(it.addonSubtitles, it.isLoadingAddonSubtitles, it.selectedAddonSubtitle?.url) }
                .distinctUntilChanged(),
            playerSettingsDataStore.playerSettings.map { it.secondSubtitleAutoLanguage }.distinctUntilChanged()
        ) { subs, language -> subs to language }
            .collectLatest { (subs, language) ->
                val (list, loading, _) = subs
                if (language == null || loading || list.isEmpty()) return@collectLatest
                val listKey = list.map { it.url }.hashCode()
                if (secondAutoTriedFor == listKey) return@collectLatest
                delay(SECOND_AUTO_SETTLE_MS) // let the main subtitle's own auto-pick go first
                val state = _uiState.value
                if (state.internalPlayerEngine == InternalPlayerEngine.MVP_PLAYER || state.secondAddonSubtitle != null) return@collectLatest
                secondAutoTriedFor = listKey
                val want = normalizeOverlayLanguageKey(language)
                val pick = secondSubtitleOptions(state.addonSubtitles, state.selectedAddonSubtitle, state.installedSubtitleAddonOrder)
                    .firstOrNull { normalizeOverlayLanguageKey(it.lang) == want } ?: return@collectLatest
                Log.d("PlayerViewModel", "Second subtitle auto: $want")
                selectSecondAddonSubtitle(pick)
            }
    }
}

private const val SECOND_AUTO_SETTLE_MS = 1500L
