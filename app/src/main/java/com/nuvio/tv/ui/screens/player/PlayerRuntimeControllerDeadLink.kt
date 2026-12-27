package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.debrid.DirectDebridPlayableResult
import android.util.Log
import com.nuvio.tv.data.local.BadStreamLinks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Longest wait for the source search to finish before the next-best pick is made from what has arrived. */
private const val DEAD_LINK_SOURCE_WAIT_MS = 15_000L

/** Most other sources tried before giving up. Each try is a quick resolve, so this covers the whole list in practice. */
private const val DEAD_LINK_MAX_TRIES = 60

/** Time budget for trying sources, so the viewer is not left waiting for long. */
private const val DEAD_LINK_TRY_BUDGET_MS = 25_000L

private const val DEAD_LINK_TAG = "DeadLinkNextBest"

/** The link that is playing stopped like a placeholder: offer the next best source instead of playing it on. */
internal fun PlayerRuntimeController.showDeadLinkCard() {
    _uiState.update { it.copy(deadLinkCardVisible = true, deadLinkCardStops = false) }
}

internal fun PlayerRuntimeController.dismissDeadLinkCard() {
    _uiState.update { it.copy(deadLinkCardVisible = false, deadLinkCardStops = false) }
}

/**
 * Plays the best source other than the dead one. The dead link is already marked, so the list no
 * longer offers it. Sources come in the order auto source selection would pick them, then in list
 * order. When none of the first few plays, the sources panel opens so the user can choose.
 */
internal fun PlayerRuntimeController.playNextBestMatchAfterDeadLink() {
    if (_uiState.value.deadLinkCardStops) return switchFromStoppingCard()
    dismissDeadLinkCard()
    val failedUrl = currentStreamUrl
    val failedAddonName = currentAddonName
    val failedInfoHash = _uiState.value.currentStreamInfoHash ?: navigationArgs.infoHash
    val videoId = currentVideoId ?: contentId
    if (videoId == null) {
        showSourcesPanel()
        return
    }
    val season = currentSeason
    val episode = currentEpisode

    sourceFallbackJob?.cancel()
    sourceFallbackJob = scope.launch {
        // Joins the shared source search, so results the stream screen already found are reused. Waits on the
        // search job itself: it starts asynchronously, so reading the list right after starting it can see nothing.
        loadSourceStreams(forceRefresh = false)
        withTimeoutOrNull(DEAD_LINK_SOURCE_WAIT_MS) { sourceStreamsJob?.join() }

        val settings = playerSettingsDataStore.playerSettings.first()
        val installedAddonNames = streamAddonsFor(videoId).map { it.displayName }.toSet()
        val pool = _uiState.value.sourceAllStreams.filter { stream ->
            !stream.isExternal() &&
                !BadStreamLinks.isBad(stream) &&
                stream.getStreamUrl() != failedUrl &&
                !(failedInfoHash != null && stream.addonName == failedAddonName &&
                    stream.getEffectiveInfoHash().equals(failedInfoHash, ignoreCase = true))
        }
        val autoPick = nextSourceFallbackCandidate(
            streams = pool,
            settings = settings,
            installedAddonNames = installedAddonNames,
            triedKeys = emptySet(),
            failedAddonName = failedAddonName,
            failedInfoHash = failedInfoHash
        )
        // Sources that already have a direct link go first, since they need no resolve step.
        val rest = pool.filterNot { it === autoPick }
        val candidates = (listOfNotNull(autoPick) + rest.filter { it.clientResolve == null } +
            rest.filter { it.clientResolve != null }).distinct()
        Log.i(DEAD_LINK_TAG, "dead link: pool=${pool.size} candidates=${candidates.size}")
        val startedAt = System.currentTimeMillis()
        for ((index, candidate) in candidates.take(DEAD_LINK_MAX_TRIES).withIndex()) {
            if (System.currentTimeMillis() - startedAt > DEAD_LINK_TRY_BUDGET_MS) {
                Log.i(DEAD_LINK_TAG, "dead link: time budget used after $index tries")
                break
            }
            val resolved = directDebridResolver.resolveToPlayableStream(candidate, season, episode)
            val playable = (resolved as? DirectDebridPlayableResult.Success)?.stream
            val url = playable?.getStreamUrl()
            if (playable == null || url.isNullOrBlank() || url == failedUrl) {
                Log.i(DEAD_LINK_TAG, "dead link: try $index skipped (${resolved::class.simpleName}) ${candidate.addonName}")
                continue
            }
            Log.i(DEAD_LINK_TAG, "dead link: try $index plays ${candidate.addonName}")
            // Keyed by the candidate as the list has it, so Mark link and Best quality keep matching the list.
            switchToSourceStream(playable, listedKey = BadStreamLinks.keyOf(candidate))
            return@launch
        }
        Log.i(DEAD_LINK_TAG, "dead link: nothing playable, opening the sources panel")
        showSourcesPanel()
    }
}
