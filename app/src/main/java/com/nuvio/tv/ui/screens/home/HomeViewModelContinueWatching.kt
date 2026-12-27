package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.data.local.hiddenTitleKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.tracking.RewatchRunPosition
import com.nuvio.tv.core.util.parseEpisodeReleaseInstant
import com.nuvio.tv.data.simkl.SimklLibraryEntry
import com.nuvio.tv.data.simkl.SimklSyncSnapshot
import com.nuvio.tv.data.simkl.mediaReference
import com.nuvio.tv.data.simkl.rewatchSessionMediaReference
import com.nuvio.tv.data.simkl.runningRewatchSessionsOf
import com.nuvio.tv.domain.model.ContinueWatchingSortMode
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.util.parseEpisodeReleaseDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal const val CW_MAX_RECENT_PROGRESS_ITEMS = 300
internal const val CW_MAX_NEXT_UP_LOOKUPS = 32
internal const val CW_MAX_NEXT_UP_CONCURRENCY = 4
internal const val CW_MAX_ENRICHMENT_CONCURRENCY = 4
internal const val CW_PROGRESS_DEBOUNCE_MS = 500L

internal data class ProgressSnapshot(
    val items: List<WatchProgress>,
    val nextUpSeeds: List<WatchProgress>,
    val hasLoadedRemoteProgress: Boolean
)

internal data class ContinueWatchingSettingsSnapshot(
    val items: List<WatchProgress>,
    val nextUpSeeds: List<WatchProgress>,
    val daysCap: Int,
    val dismissedNextUp: Set<String>,
    val showUnairedNextUp: Boolean,
    val nextUpFromFurthestEpisode: Boolean,
    val continueWatchingSortMode: ContinueWatchingSortMode,
    val watchedItemsVersion: Int,  // triggers re-evaluation when watched items change
    val hasLoadedRemoteProgress: Boolean,
    /**
     * The account's rewatch runs. A run decides which episode a series offers next, so a change of
     * the account's runs has to re-run the pipeline rather than wait for a watch to move.
     */
    val rewatchRuns: List<RewatchRunPosition> = emptyList()
)

internal class CwDebugSession {
    fun markPhase(value: String) = Unit
    fun logStart(
        snapshot: ContinueWatchingSettingsSnapshot,
        recentItemsCount: Int,
        recentSeedsCount: Int,
        cutoffMs: Long?
    ) = Unit
    fun recordInProgressCount(count: Int) = Unit
    fun recordNextUpBuildComplete(count: Int, elapsedMs: Long) = Unit
    fun recordLightweightRendered(count: Int, elapsedMs: Long) = Unit
    fun recordInitialRendered(count: Int, elapsedMs: Long) = Unit
    fun recordPartialRendered(count: Int, elapsedMs: Long) = Unit
    fun recordEnrichmentDelay(delayMs: Long) = Unit
    fun recordEnrichmentComplete(elapsedMs: Long, changed: Boolean) = Unit
    fun recordMetaCacheHit(progress: WatchProgress) = Unit
    fun recordMetaAttempt(
        progress: WatchProgress,
        type: String,
        candidateId: String,
        elapsedMs: Long,
        outcome: String
    ) = Unit
    fun recordMetaResolveFinished(
        progress: WatchProgress,
        elapsedMs: Long,
        success: Boolean,
        attempts: Int
    ) = Unit
    fun recordMetaTimeout() = Unit
    fun recordMetaError() = Unit
    fun recordTmdbIdLookup(progress: WatchProgress, candidateCount: Int, resolved: Boolean, elapsedMs: Long) = Unit
    fun recordTmdbIdCacheHit(progress: WatchProgress, resolved: Boolean) = Unit
    fun recordTmdbCall(kind: String, elapsedMs: Long, success: Boolean) = Unit
    fun recordNextUpAttempt(progress: WatchProgress) = Unit
    fun recordNextUpResult(progress: WatchProgress, reason: String, elapsedMs: Long, resolved: Boolean) = Unit
    fun recordNextUpCacheHit(progress: WatchProgress, resolved: Boolean, showUnairedNextUp: Boolean) = Unit
    fun logSummary(cancelled: Boolean = false) = Unit
}

internal fun deduplicateInProgress(items: List<WatchProgress>): List<WatchProgress> {
    // Live TV fork: a title watched from your provider and from your addons shows once.
    val (series, nonSeries) = com.nuvio.tv.livetv.ondemand.VodContinueTwins.collapse(items).partition { isSeriesTypeCW(it.contentType) }
    val latestPerShow = series
        .sortedByDescending { it.lastWatched }
        .distinctBy { it.contentId }
    return (nonSeries + latestPerShow).sortedByDescending { it.lastWatched }
}

// Same rule the player uses to resume, so CW never shows items that would restart from 0
internal fun shouldTreatAsInProgressForContinueWatching(progress: WatchProgress): Boolean =
    progress.isInProgress()

private val upcomingReleaseComparator = compareBy<ContinueWatchingItem, LocalDate?>(nullsLast()) { item ->
    parseEpisodeReleaseDate((item as? ContinueWatchingItem.NextUp)?.info?.released)
}.thenBy(nullsLast()) { item ->
    parseTimedEpisodeReleaseInstant((item as? ContinueWatchingItem.NextUp)?.info?.released)
}

private fun parseTimedEpisodeReleaseInstant(raw: String?): Instant? {
    val value = raw?.trim() ?: return null
    if (runCatching { DateTimeFormatter.ISO_DATE_TIME.parse(value) }.isFailure) {
        return runCatching { Instant.parse(value) }.getOrNull()
    }
    return parseEpisodeReleaseInstant(value)
}

internal fun sortContinueWatchingItems(
    items: List<ContinueWatchingItem>,
    mode: ContinueWatchingSortMode
): List<ContinueWatchingItem> {
    return when (mode) {
        ContinueWatchingSortMode.DEFAULT, ContinueWatchingSortMode.SPLIT_UPCOMING -> items.sortedByDescending { item ->
            when (item) {
                is ContinueWatchingItem.InProgress -> item.progress.lastWatched
                is ContinueWatchingItem.NextUp -> item.info.sortTimestamp
            }
        }

        ContinueWatchingSortMode.STREAMING_STYLE -> {
            val (released, unreleased) = items.partition { item ->
                when (item) {
                    is ContinueWatchingItem.InProgress -> true // in-progress is always released
                    is ContinueWatchingItem.NextUp -> item.info.hasAired
                }
            }

            val sortedReleased = released.sortedByDescending { item ->
                when (item) {
                    is ContinueWatchingItem.InProgress -> item.progress.lastWatched
                    is ContinueWatchingItem.NextUp -> if (item.info.isReleaseAlert) item.info.sortTimestamp else item.info.lastWatched
                }
            }

            val sortedUnreleased = unreleased.sortedWith(upcomingReleaseComparator)

            sortedReleased + sortedUnreleased
        }
    }
}

internal fun mergeContinueWatchingItems(
    inProgressItems: List<ContinueWatchingItem.InProgress>,
    nextUpItems: List<ContinueWatchingItem.NextUp>,
    mode: ContinueWatchingSortMode = ContinueWatchingSortMode.DEFAULT,
    nextUpFromFurthestEpisode: Boolean = true
): List<ContinueWatchingItem> {
    val completedSeedsByContent = nextUpItems
        .mapNotNull { item ->
            val seedSeason = item.info.seedSeason ?: return@mapNotNull null
            val seedEpisode = item.info.seedEpisode ?: return@mapNotNull null
            item.info.contentId to CompletedEpisodeSeed(
                season = seedSeason,
                episode = seedEpisode,
                completedAt = item.info.lastWatched
            )
        }
        .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    val activeInProgressItems = inProgressItems.filter { item ->
        val progress = item.progress
        !isSeriesTypeCW(progress.contentType) ||
            shouldTreatAsActiveInProgressForNextUpSuppression(
                progress = progress,
                completedSeeds = completedSeedsByContent[progress.contentId].orEmpty(),
                nextUpFromFurthestEpisode = nextUpFromFurthestEpisode
            )
    }
    val allInProgressIds = activeInProgressItems
        .asSequence()
        .map { it.progress }
        .filter { isSeriesTypeCW(it.contentType) }
        .map { it.contentId }
        .filter { it.isNotBlank() }
        .toSet()

    val filteredNextUpItems = nextUpItems.filter { item ->
        item.info.contentId !in allInProgressIds
    }

    val combined = activeInProgressItems + filteredNextUpItems

    val seen = mutableSetOf<String>()
    val deduplicated = combined.filter { item ->
        val contentId = when (item) {
            is ContinueWatchingItem.InProgress -> item.progress.contentId
            is ContinueWatchingItem.NextUp -> item.info.contentId
        }
        contentId.isBlank() || seen.add(contentId)
    }

    return sortContinueWatchingItems(deduplicated, mode)
}

/**
 * Classification of a card, carried from meta, used by the device-local age filter.
 */
internal val ContinueWatchingItem.ageRating: String?
    get() = when (this) {
        is ContinueWatchingItem.InProgress -> ageRating
        is ContinueWatchingItem.NextUp -> info.ageRating
    }

internal val ContinueWatchingItem.contentTypeForAge: String
    get() = when (this) {
        is ContinueWatchingItem.InProgress -> progress.contentType
        is ContinueWatchingItem.NextUp -> info.contentType
    }

internal val ContinueWatchingItem.contentIdForAge: String
    get() = when (this) {
        is ContinueWatchingItem.InProgress -> progress.contentId
        is ContinueWatchingItem.NextUp -> info.contentId
    }

/**
 * Filtra Continuar viendo con la puerta de edad activa. Sin límite devuelve la misma lista
 * sin resolver ni pedir nada. La clasificación se resuelve por contentId.
 */
internal suspend fun HomeViewModel.filterContinueWatchingForAge(
    items: List<ContinueWatchingItem>
): List<ContinueWatchingItem> {
    val hidden = _uiState.value.hiddenTitleKeys
    val visible = if (hidden.isEmpty()) items else items.filterNot {
        hiddenTitleKey(it.contentTypeForAge, it.contentIdForAge) in hidden
    }
    val limit = ageGate.currentLimit() ?: return visible
    return coroutineScope {
        visible.map { item ->
            async(Dispatchers.IO) {
                val rating = ageGate.ratingFor(
                    apiType = item.contentTypeForAge,
                    id = item.contentIdForAge,
                    ownRating = item.ageRating
                )
                item to com.nuvio.tv.core.profile.isAllowed(limit, rating)
            }
        }.awaitAll().filter { it.second }.map { it.first }
    }
}

/**
 * Splits items into (mainRow, upcomingRow) for [ContinueWatchingSortMode.SPLIT_UPCOMING].
 * Upcoming items are unaired NextUp episodes; everything else stays in the main row.
 * For other modes, all items go into mainRow and upcomingRow is empty.
 */
internal fun splitUpcomingItems(
    items: List<ContinueWatchingItem>,
    mode: ContinueWatchingSortMode
): Pair<List<ContinueWatchingItem>, List<ContinueWatchingItem>> {
    if (mode != ContinueWatchingSortMode.SPLIT_UPCOMING) {
        // The Calendar's cards (new episodes of shows whose bell is rung, and the
        // Upcoming row) go in here, where every update of Continue Watching passes.
        return com.nuvio.tv.livetv.calendar.CalendarHomeFeed.apply(items, emptyList())
    }
    val (upcoming, main) = items.partition { item ->
        item is ContinueWatchingItem.NextUp && !item.info.hasAired
    }
    val sortedUpcoming = upcoming.sortedWith(upcomingReleaseComparator)
    return com.nuvio.tv.livetv.calendar.CalendarHomeFeed.apply(main, sortedUpcoming)
}

/**
 * The run a card stands for and the sessions that hold it, when the card is a running rewatch.
 *
 * The same matcher the row used to place the card, so the two cannot disagree about which run
 * the card stands for. One series can hold a session on several Simkl items (an anime lists each
 * season as its own), and the card stands for all of them.
 */
private fun runningRewatchFor(
    snapshot: SimklSyncSnapshot,
    contentId: String
): Pair<RewatchRunPosition, List<SimklLibraryEntry>>? {
    val run = snapshot.rewatchRuns.firstOrNull { run -> run.matches(contentId) } ?: return null
    val sessions = snapshot.rewatchSessions.runningRewatchSessionsOf(run.contentId)
        .filter { session -> session.rewatchId != null }
        .takeIf { sessions -> sessions.isNotEmpty() }
        ?: return null
    return run to sessions
}

/**
 * Ends the run a Continue Watching card stands for, when the card is the run.
 *
 * The account holds the run, so a card of a running rewatch cannot be taken out of the row locally:
 * Continue Watching reads the sessions, and the next read, here or on any other device, would put it
 * back. Closing the session takes the card out everywhere it is read and keeps the watch history
 * Simkl already has. A card whose series runs no session is left alone.
 */
internal suspend fun HomeViewModel.closeRunningRewatchFor(contentId: String): Boolean {
    val profileId = profileManager.activeProfileId.value
    val snapshot = simklSyncRepository.state.value.snapshot
    val (run, sessions) = runningRewatchFor(snapshot, contentId) ?: return false
    // Each session is closed on its own Simkl item: the series id can name another season's item,
    // where the session would not be found.
    var closed = true
    for (session in sessions) {
        val rewatchId = session.rewatchId ?: continue
        val media = session.rewatchSessionMediaReference()
            ?: snapshot.mediaReference(contentId = run.contentId, contentType = SERIES_CONTENT_TYPE)
        if (!simklRewatchWriter.closeRewatchSession(media = media, rewatchId = rewatchId)) closed = false
    }
    if (!closed) return false
    // A close is not a dismissal: a later run of the same title must be able to show up again. So
    // every dismissal saved under any id form of the run goes, the card's own one included (closing
    // a running card saves none), and only for the profile that asked for the close.
    if (profileManager.activeProfileId.value == profileId) {
        (run.matchKeys + contentId)
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
            .forEach { key -> runCatching { traktSettingsDataStore.removeDismissedNextUpKeysForContent(key) } }
    }
    return true
}

private fun HomeViewModel.removeNextUpCardLocally(dismissKey: String) {
    _uiState.update { state ->
        state.copy(
            continueWatchingItems = state.continueWatchingItems.filterNot { item ->
                item is ContinueWatchingItem.NextUp &&
                    nextUpDismissKey(
                        item.info.contentId,
                        item.info.seedSeason,
                        item.info.seedEpisode
                    ) == dismissKey
            },
            upcomingItems = state.upcomingItems.filterNot { item ->
                item is ContinueWatchingItem.NextUp &&
                    nextUpDismissKey(
                        item.info.contentId,
                        item.info.seedSeason,
                        item.info.seedEpisode
                    ) == dismissKey
            }
        )
    }
}

internal fun HomeViewModel.removeContinueWatchingPipeline(
    contentId: String,
    season: Int? = null,
    episode: Int? = null,
    isNextUp: Boolean = false
) {
    // A YouTube video comes off its own row only; its history and saved place are left alone.
    if (com.nuvio.tv.youtube.YouTubeProgress.isYouTubeId(contentId)) {
        com.nuvio.tv.youtube.YouTubeProgress.hideFromContinueWatching(appContext, contentId)
        return
    }
    if (isNextUp) {
        val dismissKey = nextUpDismissKey(contentId, season, episode)
        val snapshot = simklSyncRepository.state.value.snapshot
        // Only the run's own card ends the run on the account. The row places cards with the
        // optimistic runs too, so the card is matched against the same list.
        val rowRuns = mergeOptimisticRewatchRuns(snapshot.rewatchRuns, cwOptimisticRewatchRuns.value)
        if (
            isRewatchRunCard(rowRuns, contentId, season, episode) &&
            runningRewatchFor(snapshot, contentId) != null
        ) {
            // The close continuation writes into the row and the dismissals, which belong to the
            // profile that asked for the close. A switch while the write is in flight must not let
            // it touch the next profile.
            val closeProfileId = profileManager.activeProfileId.value
            // The run lives on the account, so the card leaves once the close write returns. Keep
            // the current row meanwhile so closing one run cannot empty it.
            cwPendingRewatchCloseContentIds += contentId
            viewModelScope.launch {
                try {
                    // Keep the card when the account close failed: removing it locally would
                    // hide a run that is still live on Simkl.
                    if (closeRunningRewatchFor(contentId)) {
                        if (profileManager.activeProfileId.value != closeProfileId) return@launch
                        removeNextUpCardLocally(dismissKey)
                        // The writer reads the sessions back in the background. Hold the row until
                        // the run is really gone, so the card cannot come back in that window.
                        withTimeoutOrNull(5_000) {
                            simklSyncRepository.state.first { state ->
                                state.snapshot.rewatchRuns.none { run -> run.matches(contentId) }
                            }
                        }
                    }
                } finally {
                    cwPendingRewatchCloseContentIds -= contentId
                }
            }
            return
        }
        removeNextUpCardLocally(dismissKey)
        viewModelScope.launch {
            traktSettingsDataStore.addDismissedNextUpKey(dismissKey)
            cwEnrichmentCache.removeContentId(contentId)
            watchProgressRepository.removeProgress(
                contentId = contentId,
                season = null,
                episode = null
            )
        }
        return
    }
    // Live TV fork: the same title's other copies (provider / addons) go with it.
    val ids = listOf(contentId) + com.nuvio.tv.livetv.ondemand.VodContinueTwins.twinsOf(contentId)
    val removedAt = System.currentTimeMillis()
    ids.forEach { id ->
        pendingCwExplicitRemovals[id] = removedAt
        cwEnrichedInProgressOverlay.keys.removeAll { it == id || it.startsWith("$id:") }
        cwEnrichedNextUpOverlay.remove(id)
    }
    synchronized(discoveredOlderNextUpItems) {
        discoveredOlderNextUpItems.removeAll { it.info.contentId in ids }
    }
    viewModelScope.launch {
        // Optimistic UI: remove the item from the CW list immediately
        // so the user sees instant feedback while the DataStore write propagates.
        _uiState.update { state ->
            state.copy(
                continueWatchingItems = state.continueWatchingItems.filterNot { item ->
                    when (item) {
                        is ContinueWatchingItem.InProgress -> item.progress.contentId in ids
                        is ContinueWatchingItem.NextUp -> item.info.contentId in ids
                    }
                },
                upcomingItems = state.upcomingItems.filterNot { item ->
                    when (item) {
                        is ContinueWatchingItem.InProgress -> item.progress.contentId in ids
                        is ContinueWatchingItem.NextUp -> item.info.contentId in ids
                    }
                },
                notflixCwPhase = NotflixRowPhase.READY
            )
        }
        cwEnrichmentCache.removeContentId(contentId)
        val targetSeason = if (isNextUp) season else null
        val targetEpisode = if (isNextUp) episode else null
        ids.forEach { id ->
        watchProgressRepository.removeProgress(
                contentId = id,
            season = targetSeason,
            episode = targetEpisode
        )
        }
    }
}
