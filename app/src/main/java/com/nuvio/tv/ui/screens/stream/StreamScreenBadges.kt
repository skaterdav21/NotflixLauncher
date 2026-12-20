package com.nuvio.tv.ui.screens.stream

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.flattenInSearchOrder
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal inline fun StreamScreenViewModel.updateUiStateIfChanged(
    transform: (StreamScreenUiState) -> StreamScreenUiState
) {
    _uiState.update { state ->
        val next = transform(state)
        if (next == state) state else next
    }
}
internal fun StreamScreenViewModel.scheduleStreamBadgePresentation(groups: List<AddonStreams>) {
    // Only process addon groups that haven't been badged yet
    val newGroups = groups.filter { it.addonName !in badgedAddonNames }
    if (newGroups.isEmpty()) return

    // Don't cancel a running job — let it finish its current addons.
    // After it completes, it will check for any new addons that arrived.
    if (streamBadgePresentationJob?.isActive == true) return

    streamBadgePresentationJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
        // Nothing can match without active filters, so skip rebuilding the
        // stream lists for every chunk.
        if (!streamBadgePresentation.hasActiveFilters()) {
            badgedAddonNames = badgedAddonNames + newGroups.map { it.addonName }.toSet()
            return@launch
        }
        var pending = newGroups
        while (pending.isNotEmpty()) {
            val allNewStreams = pending.flatMap { it.streams }
            val chunks = allNewStreams.chunked(5)
            for (chunk in chunks) {
                ensureActive()
                val chunkGroup = AddonStreams(addonName = "", addonLogo = null, streams = chunk)
                val badgedChunk = streamBadgePresentation.apply(listOf(chunkGroup))
                    .firstOrNull()?.streams ?: chunk
                ensureActive()
                val badgedByKey = badgedChunk.associateBy { it.badgeMergeKey() }
                updateUiStateIfChanged { state ->
                    val updatedAddonStreams = state.addonStreams.map { group ->
                        group.copy(
                            streams = group.streams.map { stream ->
                                badgedByKey[stream.badgeMergeKey()] ?: stream
                            }
                        )
                    }
                    val updatedAllStreams = updatedAddonStreams.flattenInSearchOrder()
                    val currentFilter = state.selectedAddonFilter
                    val fullFiltered = viewOf(updatedAllStreams, currentFilter)
                    streamFilterFullList = fullFiltered
                    val pageEnd = state.filteredStreams.size
                        .coerceAtLeast(STREAM_FILTER_PAGE_SIZE.coerceAtMost(fullFiltered.size))
                        .coerceAtMost(fullFiltered.size)
                    state.copy(
                        addonStreams = updatedAddonStreams,
                        allStreams = updatedAllStreams,
                        filteredStreams = if (pageEnd >= fullFiltered.size) fullFiltered
                            else fullFiltered.subList(0, pageEnd)
                    )
                }
            }
            // Mark processed addons as done
            badgedAddonNames = badgedAddonNames + pending.map { it.addonName }.toSet()
            // Check if new addons arrived while we were processing
            val currentAddons = _uiState.value.addonStreams
            pending = currentAddons.filter { it.addonName !in badgedAddonNames }
        }
    }
}
