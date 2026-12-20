package com.nuvio.tv.ui.screens.detail

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaTrailer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import com.nuvio.tv.R
import com.nuvio.tv.core.build.AppFeaturePolicy

internal fun MetaDetailsViewModel.applyTrailerHandoff() {
    val transfer = backgroundTrailerController.pendingTransfer(itemId)
    val poolHandoff = if (transfer == null) trailerPlayerPool.peekHandoff(itemId) else null
    if (transfer == null && poolHandoff == null) return
    if (isServerItem || !AppFeaturePolicy.inAppTrailerPlaybackEnabled) {
        backgroundTrailerController.cancelTransfer(itemId)
        trailerPlayerPool.cancelHandoff(itemId)
        return
    }
    val playInBackground = trailerPlayerPool.playInBackgroundPreference
    trailerHandoffActive = true
    trailerHasPlayed = true
    handoffTrailerYoutubeKey = transfer?.youtubeKey ?: poolHandoff?.youtubeKey
    _uiState.update { state ->
        state.copy(
            trailerUrl = transfer?.videoUrl ?: poolHandoff?.videoUrl,
            trailerAudioUrl = transfer?.audioUrl ?: poolHandoff?.audioUrl,
            isTrailerLoading = false
        )
    }
    setTrailerPlaybackState(
        isPlaying = !playInBackground,
        showControls = false,
        hideLogo = false,
        isBackgroundPlaying = playInBackground
    )
}
internal fun MetaDetailsViewModel.withHandoffTrailer(meta: Meta): Meta {
    val key = handoffTrailerYoutubeKey?.takeIf { it.isNotBlank() } ?: return meta
    if (meta.trailers.any { it.ytId == key }) return meta
    return meta.copy(trailers = listOf(MetaTrailer(type = "Trailer", ytId = key)) + meta.trailers)
}
internal fun MetaDetailsViewModel.fetchTrailerUrl() {
    if (isServerItem) return
    if (trailerHandoffActive) return
    val meta = _uiState.value.meta ?: return
    val appLanguage = trailerAppLanguage
    val languageYtId = if (appLanguage == null) null else {
        meta.trailers.firstNotNullOfOrNull {
            it.ytId?.takeIf { id -> id.isNotBlank() &&
                com.nuvio.tv.data.trailer.matchesNotflixTrailerLanguage(it.lang, appLanguage) }
        }
    }
    val fallbackYtId = languageYtId ?: meta.trailerYtIds.firstOrNull()
    // A trailer in the app language beats an add-on's direct url, which beats any other YouTube one.
    val fallbackTrailerUrl = meta.trailerUrls.firstOrNull()?.takeIf { languageYtId == null }

    trailerFetchJob?.cancel()
    trailerFetchJob = viewModelScope.launch {
        _uiState.update { state ->
            if (state.isTrailerLoading) state else state.copy(isTrailerLoading = true)
        }

        val year = meta.releaseInfo?.let { info ->
            if (info.isBlank()) null
            else Regex("""\b(19|20)\d{2}\b""").find(info)?.value
        }

        val tmdbId = try {
            tmdbService.ensureTmdbId(meta.id, meta.apiType, fallbackImdbId = meta.imdbId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        val inAppSource = if (AppFeaturePolicy.inAppTrailerPlaybackEnabled) {
            trailerService.getTrailerPlaybackSource(
                title = meta.name,
                year = year,
                tmdbId = tmdbId,
                type = meta.apiType,
                appLanguage = appLanguage
            ) ?: fallbackTrailerUrl?.let { url ->
                com.nuvio.tv.data.trailer.TrailerPlaybackSource(videoUrl = url)
            } ?: fallbackYtId?.let { ytId ->
                trailerService.getTrailerPlaybackSourceFromYouTubeUrl(
                    youtubeUrl = "https://www.youtube.com/watch?v=$ytId",
                    title = meta.name,
                    year = year
                )
            }
        } else {
            null
        }
        val externalSource = if (inAppSource == null && !AppFeaturePolicy.youTubeTrailerPlaybackEnabled) {
            val externalUrl = if (AppFeaturePolicy.externalTrailerPlaybackEnabled) {
                trailerService.getExternalTrailerUrl(
                    tmdbId = tmdbId,
                    type = meta.apiType,
                    appLanguage = appLanguage
                ) ?: fallbackTrailerUrl ?: fallbackYtId?.let { ytId ->
                    "https://www.youtube.com/watch?v=$ytId"
                }
            } else {
                null
            }
            externalUrl?.let { com.nuvio.tv.data.trailer.TrailerPlaybackSource(videoUrl = it) }
        } else {
            null
        }
        trailerUrlIsExternal = inAppSource == null && externalSource != null
        val source = inAppSource ?: externalSource
        val url = source?.videoUrl
        val audioUrl = source?.audioUrl
        if (trailerAppLanguage != appLanguage) return@launch

        _uiState.update { state ->
            if (state.trailerUrl == url &&
                state.trailerAudioUrl == audioUrl &&
                !state.isTrailerLoading
            ) {
                state
            } else {
                state.copy(
                    trailerUrl = url,
                    trailerAudioUrl = audioUrl,
                    isTrailerLoading = false
                )
            }
        }

        if (url != null && isPlayButtonFocused && AppFeaturePolicy.inAppTrailerPlaybackEnabled && !trailerUrlIsExternal) {
            startIdleTimer()
        }
    }
}
internal fun MetaDetailsViewModel.startIdleTimer() {
    idleTimerJob?.cancel()
    if (!AppFeaturePolicy.inAppTrailerPlaybackEnabled || trailerUrlIsExternal) return

    val state = _uiState.value
    if (state.trailerUrl == null || state.isTrailerPlaying || state.isBackgroundTrailerPlaying) return
    if (!trailerAutoplayEnabled) return
    if (trailerPlayerPool.watchedItemId == itemId) {
        trailerPlayerPool.watchedItemId = null
        trailerHasPlayed = true
    }
    if (trailerHasPlayed) return
    if (!isPlayButtonFocused) return

    idleTimerJob = viewModelScope.launch {
        delay(trailerDelayMs)
        setTrailerPlaybackState(
            isPlaying = !trailerPlayInBackground,
            showControls = false,
            hideLogo = false,
            isBackgroundPlaying = trailerPlayInBackground
        )
    }
}
internal fun MetaDetailsViewModel.handlePlayButtonFocused() {
    if (isPlayButtonFocused) return
    isPlayButtonFocused = true
    startIdleTimer()
}
internal fun MetaDetailsViewModel.handleUserInteraction() {
    val state = _uiState.value
    val shouldStopAutoTrailer = state.isTrailerPlaying && !state.showTrailerControls
    val hasActiveIdleTimer = idleTimerJob?.isActive == true
    if (!isPlayButtonFocused && !hasActiveIdleTimer && !shouldStopAutoTrailer) {
        return
    }

    idleTimerJob?.cancel()
    isPlayButtonFocused = false

    if (shouldStopAutoTrailer) {
        trailerHasPlayed = true
        setTrailerPlaybackState(
            isPlaying = false,
            showControls = false,
            hideLogo = false
        )
    }
}
internal fun MetaDetailsViewModel.handleLifecyclePause() {
    idleTimerJob?.cancel()
    isPlayButtonFocused = false
    dismissSharedTrailerOverlay()
    val state = _uiState.value
    if ((state.isTrailerPlaying && !state.showTrailerControls) || state.isBackgroundTrailerPlaying) {
        trailerHasPlayed = true
        setTrailerPlaybackState(isPlaying = false, showControls = false, hideLogo = false)
    }
}
internal fun MetaDetailsViewModel.handleTrailerButtonClick() {
    val state = _uiState.value
    if (state.trailerUrl.isNullOrBlank()) return
    if (!AppFeaturePolicy.inAppTrailerPlaybackEnabled || trailerUrlIsExternal) {
        openExternalTrailer(state.trailerUrl)
        return
    }
    idleTimerJob?.cancel()
    isPlayButtonFocused = false
    setTrailerPlaybackState(
        isPlaying = true,
        showControls = true,
        hideLogo = true
    )
}
internal fun MetaDetailsViewModel.handleTrailerEnded() {
    trailerHasPlayed = true
    isPlayButtonFocused = false
    setTrailerPlaybackState(
        isPlaying = false,
        showControls = false,
        hideLogo = false
    )
}
internal fun MetaDetailsViewModel.handleTrailerBackPress() {
    val continueInBackground = shouldContinueTrailerInBackgroundOnBack(
        isTrailerPlaying = _uiState.value.isTrailerPlaying,
        autoplayEnabled = trailerAutoplayEnabled,
        playInBackground = trailerPlayInBackground
    )
    if (!continueInBackground) {
        handleTrailerEnded()
        return
    }
    // Hand the running trailer back to the detail page without restarting it.
    trailerHasPlayed = true
    isPlayButtonFocused = false
    idleTimerJob?.cancel()
    setTrailerPlaybackState(
        isPlaying = false,
        showControls = false,
        hideLogo = false,
        isBackgroundPlaying = true
    )
}
internal fun MetaDetailsViewModel.scheduleSpeculativeStreamPrewarm() {
    val state = _uiState.value
    val meta = state.meta ?: return
    val isSeries = meta.apiType.equals("series", ignoreCase = true) ||
        meta.apiType.equals("tv", ignoreCase = true)
    val next = state.nextToWatch
    val targetVideoId: String
    val targetSeason: Int?
    val targetEpisode: Int?
    if (isSeries) {
        targetVideoId = next?.nextVideoId?.takeIf { it.isNotBlank() }
            ?: state.episodesForSeason.firstOrNull()?.id
            ?: return
        targetSeason = next?.nextSeason ?: state.selectedSeason
        targetEpisode = next?.nextEpisode ?: state.episodesForSeason.firstOrNull()?.episode
    } else {
        targetVideoId = meta.id
        targetSeason = null
        targetEpisode = null
    }
    val key = "${meta.apiType}|$targetVideoId|$targetSeason|$targetEpisode"
    if (lastPrewarmedKey == key) return
    lastPrewarmedKey = key
    streamPrewarmJob?.cancel()
    streamPrewarmJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        delay(450L)
        streamRepository.prewarmStreams(
            type = meta.apiType,
            videoId = targetVideoId,
            season = targetSeason,
            episode = targetEpisode
        )
    }
}

internal fun MetaDetailsViewModel.handlePlaySeasonRecap(seasonNumber: Int) {
    val meta = _uiState.value.meta ?: return
    if (seasonNumber <= 0) return
    val title = localizedContext.getString(R.string.recap_season_button, seasonNumber)
    val recapTrailer = MetaTrailer(
        name = title,
        ytId = "recap:$seasonNumber",
        source = "recap",
        type = "Recap"
    )
    idleTimerJob?.cancel()
    isPlayButtonFocused = false
    if (_uiState.value.isTrailerPlaying || _uiState.value.isBackgroundTrailerPlaying) {
        setTrailerPlaybackState(isPlaying = false, showControls = false, hideLogo = false)
    }
    _uiState.update { state ->
        state.copy(
            isSharedTrailerOverlayVisible = true,
            isSharedTrailerLoading = true,
            sharedTrailerUrl = null,
            sharedTrailerAudioUrl = null,
            sharedTrailerErrorMessage = null,
            selectedSharedTrailer = recapTrailer
        )
    }
    viewModelScope.launch {
        val lang = localizedContext.resources.configuration.locales[0]?.language
            ?.takeIf { it.isNotBlank() }
            ?: java.util.Locale.getDefault().language
        val source = trailerService.getSeasonRecapPlaybackSource(
            showTitle = meta.name,
            seasonNumber = seasonNumber,
            language = lang
        )
        _uiState.update { state ->
            if (state.selectedSharedTrailer?.ytId != recapTrailer.ytId) {
                state
            } else {
                state.copy(
                    isSharedTrailerOverlayVisible = true,
                    isSharedTrailerLoading = false,
                    sharedTrailerUrl = source?.videoUrl,
                    sharedTrailerAudioUrl = source?.audioUrl,
                    sharedTrailerErrorMessage = if (source == null) {
                        localizedContext.getString(R.string.recap_not_found, seasonNumber)
                    } else {
                        null
                    }
                )
            }
        }
    }
}

internal fun MetaDetailsViewModel.handleSharedTrailerSelected(trailer: MetaTrailer) {
    val ytId = trailer.ytId?.trim().orEmpty()
    val directUrl = trailer.url?.trim()?.takeIf { ytId.isBlank() && it.isNotBlank() }
    if (ytId.isBlank() && directUrl == null) {
        _uiState.update { state ->
            state.copy(
                isSharedTrailerOverlayVisible = true,
                isSharedTrailerLoading = false,
                sharedTrailerUrl = null,
                sharedTrailerAudioUrl = null,
                sharedTrailerErrorMessage = localizedContext.getString(R.string.detail_trailer_error),
                selectedSharedTrailer = trailer
            )
        }
        return
    }

    val playsInApp = AppFeaturePolicy.inAppTrailerPlaybackEnabled &&
        (directUrl != null || AppFeaturePolicy.youTubeTrailerPlaybackEnabled)
    if (!playsInApp && AppFeaturePolicy.externalTrailerPlaybackEnabled) {
        openExternalTrailer(directUrl ?: "https://www.youtube.com/watch?v=$ytId")
        return
    }

    idleTimerJob?.cancel()
    isPlayButtonFocused = false
    if (_uiState.value.isTrailerPlaying || _uiState.value.isBackgroundTrailerPlaying) {
        setTrailerPlaybackState(
            isPlaying = false,
            showControls = false,
            hideLogo = false
        )
    }

    if (directUrl != null) {
        _uiState.update { state ->
            state.copy(
                isSharedTrailerOverlayVisible = true,
                isSharedTrailerLoading = false,
                sharedTrailerUrl = directUrl,
                sharedTrailerAudioUrl = null,
                sharedTrailerErrorMessage = null,
                selectedSharedTrailer = trailer
            )
        }
        return
    }

    _uiState.update { state ->
        state.copy(
            isSharedTrailerOverlayVisible = true,
            isSharedTrailerLoading = true,
            sharedTrailerUrl = null,
            sharedTrailerAudioUrl = null,
            sharedTrailerErrorMessage = null,
            selectedSharedTrailer = trailer
        )
    }

    viewModelScope.launch {
        val meta = _uiState.value.meta
        val year = meta?.releaseInfo?.let { info ->
            if (info.isBlank()) null else Regex("""\b(19|20)\d{2}\b""").find(info)?.value
        }
        val source = trailerService.getTrailerPlaybackSourceFromYouTubeUrl(
            youtubeUrl = "https://www.youtube.com/watch?v=$ytId",
            title = meta?.name,
            year = year
        )

        _uiState.update { state ->
            if (state.selectedSharedTrailer?.playbackKey != trailer.playbackKey) {
                state
            } else {
                state.copy(
                    isSharedTrailerOverlayVisible = true,
                    isSharedTrailerLoading = false,
                    sharedTrailerUrl = source?.videoUrl,
                    sharedTrailerAudioUrl = source?.audioUrl,
                    sharedTrailerErrorMessage = if (source == null) {
                        localizedContext.getString(R.string.detail_trailer_error)
                    } else {
                        null
                    }
                )
            }
        }
    }
}
internal fun MetaDetailsViewModel.openExternalTrailer(url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
internal fun MetaDetailsViewModel.retrySharedTrailer() {
    val selected = _uiState.value.selectedSharedTrailer ?: return
    if (selected.source == "recap" || selected.ytId?.startsWith("recap:") == true) {
        val season = selected.ytId?.removePrefix("recap:")?.toIntOrNull()
        if (season != null && season > 0) {
            handlePlaySeasonRecap(season)
            return
        }
    }
    handleSharedTrailerSelected(selected)
}
internal fun MetaDetailsViewModel.dismissSharedTrailerOverlay() {
    _uiState.update { state ->
        state.copy(
            isSharedTrailerOverlayVisible = false,
            isSharedTrailerLoading = false,
            sharedTrailerUrl = null,
            sharedTrailerAudioUrl = null,
            sharedTrailerErrorMessage = null
        )
    }
}
internal fun MetaDetailsViewModel.mergeTrailers(existing: List<MetaTrailer>, incoming: List<MetaTrailer>): List<MetaTrailer> {
    if (existing.isEmpty()) return incoming.distinctBy { it.playbackKey ?: it.name ?: it.type ?: "" }
    if (incoming.isEmpty()) return existing

    val merged = LinkedHashMap<String, MetaTrailer>()

    fun keyOf(trailer: MetaTrailer): String {
        val yt = trailer.ytId?.trim().orEmpty()
        if (yt.isNotBlank()) return "yt:$yt"
        val url = trailer.url?.trim().orEmpty()
        if (url.isNotBlank()) return "url:$url"
        val fallback = listOf(trailer.name, trailer.type, trailer.lang)
            .joinToString("|") { it?.trim()?.lowercase().orEmpty() }
        return "meta:$fallback"
    }

    incoming.forEach { trailer -> merged.putIfAbsent(keyOf(trailer), trailer) }
    existing.forEach { trailer ->
        val key = keyOf(trailer)
        val old = merged[key]
        if (old == null || (old.lang.isNullOrBlank() && !trailer.lang.isNullOrBlank())) {
            merged[key] = trailer
        }
    }
    return merged.values.toList()
}
