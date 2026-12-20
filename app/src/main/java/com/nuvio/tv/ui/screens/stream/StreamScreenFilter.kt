package com.nuvio.tv.ui.screens.stream

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.flattenInSearchOrder
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal fun StreamScreenViewModel.arrangeUsenetOutcomes(unplayable: com.nuvio.tv.core.usenet.UnplayableReleases) {
    val availableFirst = usenetSourceSettings.read().availableFirst
    updateUiStateIfChanged { state ->
        val groups = com.nuvio.tv.core.usenet.BuiltInUsenetService.arrangeOutcomes(state.addonStreams, unplayable::contains,
            unplayable::played, availableFirst, unplayable::sibling)
        if (groups == state.addonStreams) return@updateUiStateIfChanged state
        val allStreams = groups.flattenInSearchOrder()
        val fullFiltered = state.selectedAddonFilter?.let { filter -> allStreams.filter { it.addonGroupName == filter } } ?: allStreams
        streamFilterFullList = fullFiltered
        val pageEnd = state.filteredStreams.size.coerceAtLeast(STREAM_FILTER_PAGE_SIZE.coerceAtMost(fullFiltered.size))
            .coerceAtMost(fullFiltered.size)
        state.copy(addonStreams = groups, allStreams = allStreams,
            filteredStreams = if (pageEnd >= fullFiltered.size) fullFiltered else fullFiltered.subList(0, pageEnd))
    }
}
internal fun StreamScreenViewModel.filterByAddon(addonName: String?) {
    streamFilterExpandJob?.cancel()
    updateUiStateIfChanged { state ->
        if (state.selectedAddonFilter == addonName) {
            return@updateUiStateIfChanged state
        }
        val fullFiltered = viewOf(state.allStreams, addonName)
        streamFilterFullList = fullFiltered
        val paginatedStreams = if (fullFiltered.size > STREAM_FILTER_PAGE_SIZE) {
            fullFiltered.subList(0, STREAM_FILTER_PAGE_SIZE)
        } else {
            fullFiltered
        }
        state.copy(
            selectedAddonFilter = addonName,
            filteredStreams = paginatedStreams
        )
    }
}
/**
 * The links of one view (All, or one source). With Best quality first they're ranked by the order worked
 * out for every link; while that order is being worked out (off the main thread), links keep their source order.
 */
internal fun StreamScreenViewModel.viewOf(all: List<Stream>, addonName: String?): List<Stream> {
    val chosen = (if (addonName == null) all else all.filter { it.addonGroupName == addonName })
        .filterNot { com.nuvio.tv.data.local.BadStreamLinks.isBad(it) }
    if (!listSortBestFirst || all.isEmpty()) return groupStreamsByProvider(chosen)
    val order = listOrder
    if (order == null || !order.covers(all)) scheduleListOrder(all)
    return order?.takeIf { it.covers(chosen) }?.apply(chosen) ?: groupStreamsByProvider(chosen)
}
internal fun StreamScreenViewModel.scheduleListOrder(all: List<Stream>) {
    synchronized(listOrderLock) {
        listOrderJob?.cancel()
        listOrderJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            delay(150) // links arrive in bursts: rank once they settle
            val order = com.nuvio.tv.core.player.StreamListOrder.of(all, listQualityRules, listLowQuality) { it.badgeMergeKey() }
            ensureActive()
            listOrder = order
            updateUiStateIfChanged { state ->
                if (!order.covers(state.allStreams)) return@updateUiStateIfChanged state
                val full = order.apply(
                    (state.selectedAddonFilter?.let { name -> state.allStreams.filter { it.addonGroupName == name } }
                        ?: state.allStreams).filterNot { com.nuvio.tv.data.local.BadStreamLinks.isBad(it) }
                )
                streamFilterFullList = full
                val pageEnd = state.filteredStreams.size
                    .coerceAtLeast(STREAM_FILTER_PAGE_SIZE.coerceAtMost(full.size))
                    .coerceAtMost(full.size)
                state.copy(filteredStreams = if (pageEnd >= full.size) full else full.subList(0, pageEnd))
            }
        }
    }
}
fun StreamScreenViewModel.expandFilteredStreamsIfNeeded() {
    val current = _uiState.value.filteredStreams
    val full = streamFilterFullList
    if (current.size >= full.size) return
    val nextEnd = (current.size + STREAM_FILTER_PAGE_SIZE).coerceAtMost(full.size)
    updateUiStateIfChanged {
        it.copy(filteredStreams = full.subList(0, nextEnd))
    }
}
fun StreamScreenViewModel.abandonPendingUsenetPlayback() = pendingUsenetPlayback.release()
