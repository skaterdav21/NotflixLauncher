package com.nuvio.tv.ui.screens.stream

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.util.parseRuntimeMinutes
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.livetv.ondemand.OnDemandStreams
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.util.localizedGenreLabel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun StreamScreenViewModel.shouldAttemptEmbeddedMetaStreamLookup(): Boolean {
    if (serverStreams.isNativeRequest(videoId)) return false
    val metaId = contentId?.takeIf { it.isNotBlank() } ?: return false
    if (contentType.isBlank()) return false
    if (metaRepository.getCachedMeta(contentType, metaId)?.videos?.any {
            it.id == videoId && it.streams.isNotEmpty()
        } == true) return true
    if (contentType.equals("other", ignoreCase = true)) return true

    val canonicalVideoMetaId = videoId.substringBefore(":")
    return !metaId.equals(canonicalVideoMetaId, ignoreCase = true)
}
internal suspend fun StreamScreenViewModel.updateSourceChipsForFetchStart(
    installedAddons: List<com.nuvio.tv.domain.model.Addon>,
    directDebridSourceNames: List<String>,
    serverSourceNames: List<String>,
    includePlugins: Boolean,
    alreadySucceededNames: Set<String> = emptySet()
) {
    val addonNames = installedAddons
        .filter { it.supportsStreamResourceForChip(contentType) }
        .map { it.displayName }

    val pluginNames = try {
        if (includePlugins && pluginManager.pluginsEnabled.first()) {
            val groupByRepository = pluginManager.groupStreamsByRepository.first()
            val scrapers = pluginManager.enabledScrapers.first()
                .filter { it.supportsType(contentType) }
            if (groupByRepository) {
                val repositoriesById = pluginManager.repositories.first().associateBy { it.id }
                scrapers
                    .map { scraper ->
                        repositoriesById[scraper.repositoryId]?.name?.takeIf { it.isNotBlank() } ?: scraper.name
                    }
                    .distinct()
            } else {
                scrapers
                    .map { it.name }
                    .distinct()
            }
        } else {
            emptyList()
        }
    } catch (_: Exception) {
        emptyList()
    }

    val orderedNames = (directDebridSourceNames + serverSourceNames + addonNames + pluginNames).distinct()
    if (orderedNames.isEmpty()) {
        updateUiStateIfChanged { it.copy(sourceChips = emptyList()) }
        return
    }

    updateUiStateIfChanged { state ->
        state.copy(
            sourceChips = orderedNames.map { name ->
                if (name in alreadySucceededNames) {
                    SourceChipItem(name = name, status = SourceChipStatus.SUCCESS)
                } else {
                    SourceChipItem(name = name, status = SourceChipStatus.LOADING)
                }
            }
        )
    }
}
internal fun StreamScreenViewModel.updateSourceChipsForEmbedded(name: String) {
    updateUiStateIfChanged { state ->
        val chips = if (state.sourceChips.any { it.name == name }) {
            state.sourceChips.map { chip ->
                if (chip.name == name) chip.copy(status = SourceChipStatus.SUCCESS) else chip
            }
        } else {
            listOf(SourceChipItem(name = name, status = SourceChipStatus.SUCCESS))
        }
        state.copy(sourceChips = chips)
    }
}
internal fun StreamScreenViewModel.mergeSourceChipStatuses(
    existing: List<SourceChipItem>,
    succeededNames: List<String>
): List<SourceChipItem> {
    if (existing.isEmpty()) {
        return succeededNames.distinct().map { name ->
            SourceChipItem(name = name, status = SourceChipStatus.SUCCESS)
        }
    }

    val successSet = succeededNames.toSet()
    val updated = existing.filter { it.status != SourceChipStatus.SUCCESS || it.name in successSet }
        .map { chip -> if (chip.name in successSet) chip.copy(status = SourceChipStatus.SUCCESS) else chip }
        .toMutableList()

    val knownNames = updated.map { it.name }.toSet()
    succeededNames.forEach { name ->
        if (name !in knownNames) {
            updated += SourceChipItem(name = name, status = SourceChipStatus.SUCCESS)
        }
    }
    return updated
}
/**
 * Your add-ons didn't answer (often a VPN address they refuse or limit for a moment), so the list
 * holds only On Demand copies. Say so instead of looking like a normal result, try the add-ons
 * once more after a short pause, and leave Refresh for later tries.
 */
internal fun StreamScreenViewModel.noteOnDemandOnly(data: List<AddonStreams>?) {
    val onlyOnDemand = !data.isNullOrEmpty() && data.all { it.addonName == OnDemandStreams.GROUP_NAME }
    val sourcesFailed = _uiState.value.sourceChips.any {
        it.status == SourceChipStatus.ERROR && it.name != OnDemandStreams.GROUP_NAME
    }
    if (!onlyOnDemand || !sourcesFailed) {
        updateUiStateIfChanged { if (it.sourceNotice == null) it else it.copy(sourceNotice = null) }
        return
    }
    if (onDemandOnlyRetried) {
        updateUiStateIfChanged { it.copy(sourceNotice = R.string.stream_notice_addons_failed) }
        return
    }
    onDemandOnlyRetried = true
    updateUiStateIfChanged { it.copy(sourceNotice = R.string.stream_notice_addons_retrying) }
    val request = streamLoadRequestId
    onDemandOnlyRetryJob = viewModelScope.launch {
        delay(3_000L)
        // Only the add-ons that failed are asked again; what's listed stays, nothing auto-plays.
        if (request == streamLoadRequestId && hostInForeground.value) loadStreams(recovering = true)
    }
}
internal fun StreamScreenViewModel.markRemainingSourceChipsAsError() {
    var markedAnyError = false
    updateUiStateIfChanged { state ->
        val hasPending = state.sourceChips.any { it.status == SourceChipStatus.LOADING }
        if (!hasPending) return@updateUiStateIfChanged state
        markedAnyError = true
        state.copy(
            sourceChips = state.sourceChips.map { chip ->
                if (chip.status == SourceChipStatus.LOADING) {
                    chip.copy(status = SourceChipStatus.ERROR)
                } else {
                    chip
                }
            }
        )
    }
    if (markedAnyError) {
        scheduleErrorChipRemoval()
    }
}
internal fun StreamScreenViewModel.scheduleErrorChipRemoval() {
    sourceChipErrorDismissJob?.cancel()
    sourceChipErrorDismissJob = viewModelScope.launch {
        delay(1600L)
        updateUiStateIfChanged { state ->
            val remaining = state.sourceChips.filterNot { it.status == SourceChipStatus.ERROR }
            if (remaining.size == state.sourceChips.size) state else state.copy(sourceChips = remaining)
        }
    }
}
internal suspend fun StreamScreenViewModel.getEmbeddedStreamsFromMeta(): AddonStreams? {
    val metaId = contentId?.takeIf { it.isNotBlank() } ?: return null
    val cached = metaRepository.getCachedMeta(contentType, metaId)
        ?.takeIf { meta -> meta.videos.any { it.id == videoId && it.streams.isNotEmpty() } }
    val meta = cached ?: run {
        val result = metaRepository.getMetaFromAllAddons(type = contentType, id = metaId)
            .first { it !is NetworkResult.Loading }
        (result as? NetworkResult.Success)?.data
    } ?: return null
    val video = meta.videos.firstOrNull { it.id == videoId } ?: return null
    if (video.streams.isEmpty()) return null

    val streams = video.streams.map { stream ->
        stream.copy(
            name = stream.name ?: stream.title ?: stream.description ?: embeddedStreamFallbackName,
            addonName = embeddedStreamGroupName,
            addonLogo = null
        )
    }

    return AddonStreams(
        addonName = embeddedStreamGroupName,
        addonLogo = null,
        streams = streams
    )
}
internal fun StreamScreenViewModel.loadMissingMetaDetailsIfNeeded() {
    val requiresMetadataLookup = genres.isNullOrBlank() || year.isNullOrBlank() || runtime == null
    val metaId = contentId ?: videoId.substringBefore(":")
    if (metaId.isBlank() || contentType.isBlank()) return

    viewModelScope.launch {
        val result = metaRepository.getMetaFromAllAddons(type = contentType, id = metaId)
            .first { it !is NetworkResult.Loading }

        if (result !is NetworkResult.Success) return@launch

        val meta = result.data
        playbackMetaVideos = meta.videos
        if (!requiresMetadataLookup) return@launch
        val metaGenres = meta.genres.takeIf { it.isNotEmpty() }
            ?.joinToString(" • ") { localizedGenreLabel(context, it) }
        val metaYear = meta.releaseInfo
            ?.substringBefore("-")
            ?.takeIf { it.isNotBlank() }
        val metaRuntime = extractRuntimeMinutes(meta)

        _uiState.update { state ->
            val posterValue = state.poster ?: meta.poster
            val backdropValue = state.backdrop ?: meta.backdropUrl
            val logoValue = state.logo ?: meta.logo
            val genresValue = state.genres?.takeIf { it.isNotBlank() } ?: metaGenres
            val yearValue = state.year?.takeIf { it.isNotBlank() } ?: metaYear
            val runtimeValue = state.runtime ?: metaRuntime
            if (state.poster == posterValue &&
                state.backdrop == backdropValue &&
                state.logo == logoValue &&
                state.genres == genresValue &&
                state.year == yearValue &&
                state.runtime == runtimeValue
            ) {
                state
            } else {
                state.copy(
                    poster = posterValue,
                    backdrop = backdropValue,
                    logo = logoValue,
                    genres = genresValue,
                    year = yearValue,
                    runtime = runtimeValue
                )
            }
        }
    }
}
internal fun StreamScreenViewModel.extractRuntimeMinutes(meta: Meta): Int? {
    if (season != null && episode != null) {
        return meta.videos.firstOrNull { it.season == season && it.episode == episode }?.runtime
    }
    return parseRuntimeMinutes(meta.runtime)
}
