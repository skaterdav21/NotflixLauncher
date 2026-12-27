package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.RtlKeyUtils
import com.nuvio.tv.ui.util.isRtlLayout
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.EpisodeOptionsOverlayStyle

private const val EPISODE_CARD_CONTENT_TYPE = "episode_card"
internal const val EPISODE_SCROLL_REPEAT_THROTTLE_MS = 80L
private const val EPISODE_RESTORE_FALLBACK_MS = 250L
private const val EPISODE_RESTORE_FOCUS_ATTEMPTS = 24
internal const val EPISODE_OVERLAY_PREFETCH_DELAY_MS = 120L
internal const val SEASON_POSTER_ASPECT = 2f / 3f
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun EpisodesRow(
    episodes: List<Video>,
    panelLeftFocusRequester: FocusRequester? = null,
    episodeProgressMap: Map<Pair<Int, Int>, com.nuvio.tv.domain.model.WatchProgress> = emptyMap(),
    episodeRatings: Map<Pair<Int, Int>, Double> = emptyMap(),
    watchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    rewatchedEpisodes: Set<Pair<Int, Int>> = emptySet(),
    episodeWatchedPendingKeys: Set<String> = emptySet(),
    blurUnwatchedEpisodes: Boolean = false,
    episodeOptionsOverlayStyle: EpisodeOptionsOverlayStyle = EpisodeOptionsOverlayStyle.ARTWORK,
    posterCardCornerRadiusDp: Int = 12,
    onEpisodeClick: (Video) -> Unit,
    canPlayEpisode: (Video) -> Boolean = { true },
    onEpisodeManualPlayClick: (Video) -> Unit = onEpisodeClick,
    onDownload: ((Video) -> Unit)? = null,
    onEpisodeStartFromBeginningClick: (Video) -> Unit = onEpisodeClick,
    onToggleEpisodeWatched: (Video) -> Unit,
    onMarkEpisodeRewatched: (Video) -> Unit = {},
    onUnmarkEpisodeRewatched: (Video) -> Unit = {},
    showManualPlayOption: Boolean = false,
    onMarkSeasonWatched: (Int) -> Unit = {},
    onMarkSeasonUnwatched: (Int) -> Unit = {},
    isSeasonFullyWatched: Boolean = false,
    selectedSeason: Int = 1,
    onOpenEpisodeComments: (Video) -> Unit = {},
    showOpenEpisodeComments: Boolean = false,
    onMarkPreviousEpisodesWatched: (Video) -> Unit = {},
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    onPanelDownBoundary: (() -> Unit)? = null,
    episodeFocusRequesters: MutableMap<String, FocusRequester> = mutableMapOf(),
    restoreEpisodeId: String? = null,
    restoreFocusToken: Int = 0,
    onRestoreFocusHandled: () -> Unit = {},
    onEpisodeFocused: (episodeId: String) -> Unit = {},
    scrollToEpisodeId: String? = null,
    onScrollToEpisodeHandled: () -> Unit = {},
    anchorEpisodeId: String? = null,
    windowResetKey: String? = null,
    ratingMedia: (Video) -> TrackingMediaReference? = { null },
    /**
     * Called when the user moves past the row's start (direction = -1) or end (direction = 1).
     * Return true if a season switch was triggered.
     */
    onSeasonEdgeReached: (direction: Int) -> Boolean = { false },
    /**
     * False while this row is animating out after a season change. Its cards stay focusable so the
     * focused card keeps focus until the new row takes it, but it no longer triggers season switches.
     */
    isInteractive: Boolean = true
) {
    val verticalPanel = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    val dedupedEpisodes = remember(episodes) { episodes.distinctBy { it.id } }
    var focusedEpisodeId by remember { mutableStateOf<String?>(null) }
    var optionsEpisode by remember { mutableStateOf<Video?>(null) }
    // Record and the Live TV options for the episode whose menu is open.
    val liveTvLines = com.nuvio.tv.livetv.calendar.rememberEpisodeLiveTv(
        optionsEpisode?.id, optionsEpisode?.season, optionsEpisode?.episode
    )
    val isOverlayOpen = optionsEpisode != null
    val baseMetrics = rememberEpisodeCardMetrics(posterCardCornerRadiusDp)
    val cardMetrics = if (verticalPanel) baseMetrics.copy(cardWidth = 288.dp, cardHeight = 78.dp,
        rowHorizontalPadding = 6.dp, rowVerticalPadding = 6.dp, itemSpacing = 6.dp, cornerRadius = 6.dp) else baseMetrics
    val density = LocalDensity.current
    val rowPrefetchStrategy = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 2) }
    val initialEpisodeIndex = remember(dedupedEpisodes, restoreEpisodeId, scrollToEpisodeId, anchorEpisodeId) {
        val initialEpisodeId = restoreEpisodeId ?: scrollToEpisodeId ?: anchorEpisodeId
        val targetIndex = dedupedEpisodes.indexOfFirst { it.id == initialEpisodeId }
        if (restoreEpisodeId != null) {
            (targetIndex - 1).coerceAtLeast(0)
        } else {
            targetIndex.coerceAtLeast(0)
        }
    }
    val initialEpisodeScrollOffset = remember(initialEpisodeIndex, restoreEpisodeId, cardMetrics, density) {
        if (restoreEpisodeId != null && dedupedEpisodes.indexOfFirst { it.id == restoreEpisodeId } > 0) {
            with(density) { (cardMetrics.cardWidth / 3f + cardMetrics.itemSpacing * 2f).roundToPx() }
        } else {
            0
        }
    }
    val lazyListState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialEpisodeIndex,
        initialFirstVisibleItemScrollOffset = initialEpisodeScrollOffset,
        prefetchStrategy = rowPrefetchStrategy
    )
    val episodeWindowIds = remember(dedupedEpisodes) { dedupedEpisodes.map { it.id } }
    lazyListState.keepDetailRowWindow(
        itemIds = episodeWindowIds,
        lazyKeyAt = { index -> dedupedEpisodes.getOrNull(index)?.id },
        resetKey = windowResetKey
    )
    var lastHorizontalKeyRepeatTime by remember { mutableStateOf(0L) }
    val episodeIds = remember(dedupedEpisodes) { dedupedEpisodes.mapTo(mutableSetOf()) { it.id } }
    var directionalEpisodeId by remember { mutableStateOf<String?>(null) }
    var pendingDirectionalEpisodeId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDirectionalEpisodeId, dedupedEpisodes, isOverlayOpen) {
        val target = pendingDirectionalEpisodeId ?: return@LaunchedEffect
        if (isOverlayOpen) { pendingDirectionalEpisodeId = null; return@LaunchedEffect }
        val index = dedupedEpisodes.indexOfFirst { it.id == target }
        if (index < 0) { pendingDirectionalEpisodeId = null; return@LaunchedEffect }
        val info = lazyListState.layoutInfo
        val visible = info.visibleItemsInfo.firstOrNull { it.index == index }
        val height = visible?.size ?: with(density) { cardMetrics.cardHeight.roundToPx() }
        val end = info.viewportEndOffset - info.afterContentPadding
        val previousIndex = dedupedEpisodes.indexOfFirst { it.id == directionalEpisodeId }
        val desiredTop = if (index > previousIndex) (end - height).coerceAtLeast(0) else 0
        lazyListState.scrollToItem(index, scrollOffset = -desiredTop)
        if (pendingDirectionalEpisodeId != target) return@LaunchedEffect
        if (episodeFocusRequesters[target]?.requestFocusAfterFrames(frames = 1) == true && pendingDirectionalEpisodeId == target) {
            pendingDirectionalEpisodeId = null
        }
    }
    LaunchedEffect(episodeIds, episodeFocusRequesters, isInteractive) {
        if (isInteractive) {
            episodeFocusRequesters.keys.retainAll(episodeIds)
        }
    }

    LaunchedEffect(restoreFocusToken, restoreEpisodeId, dedupedEpisodes) {
        if (restoreFocusToken <= 0 || restoreEpisodeId.isNullOrBlank()) return@LaunchedEffect
        if (dedupedEpisodes.none { it.id == restoreEpisodeId }) {
            if (dedupedEpisodes.isEmpty()) return@LaunchedEffect
            delay(EPISODE_RESTORE_FALLBACK_MS)
            if (dedupedEpisodes.none { it.id == restoreEpisodeId }) {
                onRestoreFocusHandled()
            }
            return@LaunchedEffect
        }
        val index = dedupedEpisodes.indexOfFirst { it.id == restoreEpisodeId }
        if (index >= 0) {
            val offsetPx = if (verticalPanel) 0 else with(density) { (cardMetrics.cardWidth * 2f / 3f - cardMetrics.itemSpacing).roundToPx() }
            lazyListState.scrollToItem(index, scrollOffset = -offsetPx)
        }
        repeat(EPISODE_RESTORE_FOCUS_ATTEMPTS) {
            val requester = episodeFocusRequesters[restoreEpisodeId]
            if (requester != null && requester.requestFocusAfterFrames(frames = 1)) {
                delay(EPISODE_RESTORE_FALLBACK_MS)
                onRestoreFocusHandled()
                return@LaunchedEffect
            }
            withFrameNanos { }
        }
        onRestoreFocusHandled()
    }

    LaunchedEffect(scrollToEpisodeId, dedupedEpisodes) {
        if (scrollToEpisodeId.isNullOrBlank()) return@LaunchedEffect
        val index = dedupedEpisodes.indexOfFirst { it.id == scrollToEpisodeId }
        if (index < 0) return@LaunchedEffect
        val offsetPx = if (verticalPanel) 0 else with(density) { (cardMetrics.cardWidth * 2f / 3f - cardMetrics.itemSpacing).roundToPx() }
        lazyListState.scrollToItem(index, scrollOffset = -offsetPx)
        onScrollToEpisodeHandled()
    }

    var anchorPlaced by remember { mutableStateOf(false) }
    LaunchedEffect(dedupedEpisodes) {
        if (anchorPlaced) return@LaunchedEffect
        if (!restoreEpisodeId.isNullOrBlank() || !scrollToEpisodeId.isNullOrBlank()) {
            anchorPlaced = true
            return@LaunchedEffect
        }
        val anchor = anchorEpisodeId ?: run {
            anchorPlaced = true
            return@LaunchedEffect
        }
        val index = dedupedEpisodes.indexOfFirst { it.id == anchor }
        if (index < 0) return@LaunchedEffect
        snapshotFlow { lazyListState.layoutInfo.visibleItemsInfo.map { it.index } }
            .first { it.isNotEmpty() }
        if (index !in lazyListState.layoutInfo.visibleItemsInfo.map { it.index }) {
            lazyListState.scrollToItem(index)
        }
        anchorPlaced = true
    }

    val endKey = RtlKeyUtils.endDpadKey(isRtlLayout())
    val listModifier = Modifier
            .then(if (verticalPanel) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val isHorizontalKey = if (verticalPanel) {
                    native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_UP || native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                } else native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT || native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
                if (
                    !verticalPanel &&
                    isHorizontalKey &&
                    native.action == AndroidKeyEvent.ACTION_DOWN &&
                    native.repeatCount == 0
                ) {
                    val towardEnd = native.keyCode == endKey
                    val edgeEpisodeId = if (towardEnd) {
                        dedupedEpisodes.lastOrNull()?.id
                    } else {
                        dedupedEpisodes.firstOrNull()?.id
                    }
                    if (isInteractive && edgeEpisodeId != null && focusedEpisodeId == edgeEpisodeId) {
                        val direction = if (towardEnd) 1 else -1
                        if (onSeasonEdgeReached(direction)) return@onPreviewKeyEvent true
                    }
                }
                if (
                    isHorizontalKey &&
                    native.action == AndroidKeyEvent.ACTION_DOWN &&
                    native.repeatCount > 0
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastHorizontalKeyRepeatTime < EPISODE_SCROLL_REPEAT_THROTTLE_MS) {
                        return@onPreviewKeyEvent true
                    }
                    lastHorizontalKeyRepeatTime = now
                }
                if (verticalPanel && isHorizontalKey && !isOverlayOpen) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) return@onPreviewKeyEvent true
                    if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                        val from = pendingDirectionalEpisodeId ?: directionalEpisodeId
                        val index = dedupedEpisodes.indexOfFirst { it.id == from }
                        val step = if (native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                        val nextIndex = index + step
                        if (pendingDirectionalEpisodeId != null && nextIndex !in dedupedEpisodes.indices) {
                            return@onPreviewKeyEvent true
                        }
                        if (index == dedupedEpisodes.lastIndex && step > 0 && onPanelDownBoundary != null) {
                            // A held key stops at the last episode. A fresh Down
                            // explicitly transfers ownership to the next section.
                            if (native.repeatCount == 0) onPanelDownBoundary()
                            return@onPreviewKeyEvent true
                        }
                        if (index >= 0 && nextIndex in dedupedEpisodes.indices) {
                            val info = lazyListState.layoutInfo
                            val target = info.visibleItemsInfo.firstOrNull { it.index == nextIndex }
                            val fullyVisible = target != null && target.offset >= 0 &&
                                target.offset + target.size <= info.viewportEndOffset - info.afterContentPadding
                            if (pendingDirectionalEpisodeId != null || !fullyVisible) {
                                pendingDirectionalEpisodeId = dedupedEpisodes[nextIndex].id
                                return@onPreviewKeyEvent true
                            }
                        }
                    }
                }
                false
            }
    val episodeItems: LazyListScope.() -> Unit = {
        if (verticalPanel && dedupedEpisodes.isEmpty()) {
            item { Text(stringResource(R.string.episodes_panel_no_episodes), modifier = Modifier.padding(12.dp)) }
        }
        itemsIndexed(
            items = dedupedEpisodes,
            key = { _, episode -> episode.id },
            contentType = { _, _ -> EPISODE_CARD_CONTENT_TYPE }
        ) { index, episode ->
            val seasonEp = remember(episode.season, episode.episode) { episode.season?.let { s -> episode.episode?.let { e -> s to e } } }
            val progress = remember(seasonEp, episodeProgressMap) { seasonEp?.let { episodeProgressMap[it] } }
            val imdbRating = remember(seasonEp, episodeRatings) { seasonEp?.let { episodeRatings[it] } }
            val isMarkedWatched = remember(seasonEp, watchedEpisodes) { seasonEp?.let { watchedEpisodes.contains(it) } ?: false }
            val isMarkedRewatched = remember(seasonEp, rewatchedEpisodes) { seasonEp?.let { rewatchedEpisodes.contains(it) } ?: false }
            val episodeFocusRequester = remember(episode.id) { episodeFocusRequesters.getOrPut(episode.id) { FocusRequester() } }
            val episodeOnClick = remember(episode, onEpisodeClick) { { onEpisodeClick(episode) } }
            val episodeOnLongPress = remember(episode.id) { { optionsEpisode = episode } }
            val episodeOnFocused = remember(episode.id) {
                {
                    focusedEpisodeId = episode.id
                    if (verticalPanel) directionalEpisodeId = episode.id
                    onEpisodeFocused(episode.id)
                }
            }
            val isRestoreTarget = episode.id == restoreEpisodeId
            val episodeOnFocusRestored = remember(isRestoreTarget, onRestoreFocusHandled) {
                if (isRestoreTarget) onRestoreFocusHandled else null
            }
            EpisodeCard(
                episode = episode,
                watchProgress = progress,
                imdbRating = imdbRating,
                isMarkedWatched = isMarkedWatched,
                isMarkedRewatched = isMarkedRewatched,
                blurUnwatched = blurUnwatchedEpisodes,
                suppressMarquee = isOverlayOpen,
                cardMetrics = cardMetrics,
                onClick = episodeOnClick,
                onLongPress = episodeOnLongPress,
                upFocusRequester = if (verticalPanel && index > 0) FocusRequester.Default else upFocusRequester,
                downFocusRequester = if (verticalPanel && index < dedupedEpisodes.lastIndex) FocusRequester.Default else downFocusRequester,
                panelLeftFocusRequester = panelLeftFocusRequester,
                focusRequester = episodeFocusRequester,
                isFocusEnabled = restoreEpisodeId.isNullOrBlank() || isRestoreTarget,
                onFocused = episodeOnFocused,
                onFocusRestored = episodeOnFocusRestored
            )
        }
    }
    val padding = PaddingValues(horizontal = cardMetrics.rowHorizontalPadding, vertical = cardMetrics.rowVerticalPadding)
    if (verticalPanel) {
        LazyColumn(modifier = listModifier, state = lazyListState, contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(cardMetrics.itemSpacing), content = episodeItems)
    } else {
        LazyRow(modifier = listModifier, state = lazyListState, contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(cardMetrics.itemSpacing), content = episodeItems)
    }

    optionsEpisode?.let { selectedEpisode ->
        val selectedWatched = selectedEpisode.season?.let { season ->
            selectedEpisode.episode?.let { episode ->
                episodeProgressMap[season to episode]?.isCompleted() == true
                    || watchedEpisodes.contains(season to episode)
            }
        } ?: false
        val isPending = episodeWatchedPendingKeys.contains(episodePendingKey(selectedEpisode))
        val firstEpisodeInSeason = dedupedEpisodes.minByOrNull { it.episode ?: Int.MAX_VALUE }
        val hasPreviousEpisodes = selectedEpisode.episode != null &&
            firstEpisodeInSeason?.episode != null &&
            selectedEpisode.episode > firstEpisodeInSeason.episode

        EpisodeOptionsOverlay(
            episode = selectedEpisode,
            imdbRating = selectedEpisode.season?.let { season ->
                selectedEpisode.episode?.let { episode -> episodeRatings[season to episode] }
            },
            isWatched = selectedWatched,
            isRewatched = selectedEpisode.season?.let { season ->
                selectedEpisode.episode?.let { episode -> rewatchedEpisodes.contains(season to episode) }
            } ?: false,
            hasActiveRewatch = rewatchedEpisodes.isNotEmpty(),
            blurUnwatchedEpisodes = blurUnwatchedEpisodes,
            style = episodeOptionsOverlayStyle,
            isPending = isPending,
            isSeasonFullyWatched = isSeasonFullyWatched,
            hasPreviousEpisodes = hasPreviousEpisodes,
            hasProgress = selectedEpisode.season?.let { season ->
                selectedEpisode.episode?.let { episode ->
                    episodeProgressMap[season to episode]?.let { progress ->
                        !progress.isCompleted() && progress.position > 0
                    }
                }
            } ?: false,
            onDismiss = { optionsEpisode = null },
            onNavigateEpisode = { step ->
                adjacentEpisode(dedupedEpisodes, selectedEpisode, step)?.let { optionsEpisode = it }
            },
            isPlayEnabled = canPlayEpisode(selectedEpisode),
            extraActions = buildList {
                if (onDownload != null && selectedEpisode.season != null && selectedEpisode.episode != null) {
                    add(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.home_action_download_episode) to {
                        optionsEpisode = null
                        onDownload(selectedEpisode)
                    })
                }
                liveTvLines.forEach { (label, action) -> add(label to { optionsEpisode = null; action() }) }
            },
            onPlay = {
                onEpisodeClick(selectedEpisode)
                optionsEpisode = null
            },
            onStartFromBeginning = {
                onEpisodeStartFromBeginningClick(selectedEpisode)
                optionsEpisode = null
            },
            onOpenEpisodeComments = {
                onOpenEpisodeComments(selectedEpisode)
                optionsEpisode = null
            },
            showOpenEpisodeComments = showOpenEpisodeComments,
            onPlayManually = {
                onEpisodeManualPlayClick(selectedEpisode)
                optionsEpisode = null
            },
            showPlayManually = showManualPlayOption && canPlayEpisode(selectedEpisode),
            onToggleWatched = {
                onToggleEpisodeWatched(selectedEpisode)
                optionsEpisode = null
            },
            onMarkRewatched = {
                onMarkEpisodeRewatched(selectedEpisode)
                optionsEpisode = null
            },
            onUnmarkRewatched = {
                onUnmarkEpisodeRewatched(selectedEpisode)
                optionsEpisode = null
            },
            onMarkSeasonWatched = {
                onMarkSeasonWatched(selectedSeason)
                optionsEpisode = null
            },
            onMarkSeasonUnwatched = {
                onMarkSeasonUnwatched(selectedSeason)
                optionsEpisode = null
            },
            onMarkPreviousEpisodesWatched = {
                onMarkPreviousEpisodesWatched(selectedEpisode)
                optionsEpisode = null
            },
            ratingMedia = ratingMedia(selectedEpisode)
        )
    }
}

private fun episodePendingKey(video: Video): String {
    return "${video.id}:${video.season ?: -1}:${video.episode ?: -1}"
}
