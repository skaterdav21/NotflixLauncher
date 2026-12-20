package com.nuvio.tv.ui.screens.detail

import android.util.Log
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.TraktCommentReview
import com.nuvio.tv.domain.model.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.nuvio.tv.R

internal fun MetaDetailsViewModel.loadComments(meta: Meta, forceRefresh: Boolean = false) {
    if (!traktCommentsEnabled || !traktAuthenticated || !supportsComments(meta)) {
        cancelCommentsRequests()
        _uiState.update { state ->
            state.copy(
                comments = emptyList(),
                commentsCurrentPage = 0,
                commentsPageCount = 0,
                isCommentsLoading = false,
                isCommentsLoadingMore = false,
                commentsError = null,
                shouldShowCommentsSection = false,
                commentsMode = CommentsMode.TITLE,
                commentsEpisodeTarget = null,
                selectedComment = null
            )
        }
        return
    }

    commentsJob?.cancel()
    commentsLoadMoreJob?.cancel()
    commentsJob = viewModelScope.launch {
        _uiState.update { state ->
            if (state.meta == null || state.meta.id != meta.id) {
                state
            } else {
                state.copy(
                    comments = emptyList(),
                    commentsCurrentPage = 0,
                    commentsPageCount = 0,
                    isCommentsLoading = true,
                    isCommentsLoadingMore = false,
                    commentsError = null,
                    shouldShowCommentsSection = true,
                    selectedComment = if (forceRefresh) null else state.selectedComment
                )
            }
        }

        try {
            val page = traktCommentsService.getCommentsPage(
                meta = meta,
                fallbackItemId = itemId,
                fallbackItemType = itemType,
                targetEpisode = currentCommentsEpisodeTarget(meta),
                page = 1,
                forceRefresh = forceRefresh
            )

            _uiState.update { state ->
                if (state.meta == null || state.meta.id != meta.id) {
                    state
                } else {
                    state.copy(
                        comments = page.items,
                        commentsCurrentPage = page.currentPage,
                        commentsPageCount = page.pageCount,
                        isCommentsLoading = false,
                        isCommentsLoadingMore = false,
                        commentsError = null,
                        shouldShowCommentsSection = true,
                        selectedComment = state.selectedComment?.let { selected ->
                            page.items.firstOrNull { it.id == selected.id }
                        }
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Failed to load Trakt comments for ${meta.id}: ${error.message}")
            _uiState.update { state ->
                if (state.meta == null || state.meta.id != meta.id) {
                    state
                } else {
                    state.copy(
                        comments = emptyList(),
                        commentsCurrentPage = 0,
                        commentsPageCount = 0,
                        isCommentsLoading = false,
                        isCommentsLoadingMore = false,
                        commentsError = localizedContext.getString(R.string.detail_comments_error),
                        shouldShowCommentsSection = true
                    )
                }
            }
        }
    }
}
internal fun MetaDetailsViewModel.supportsComments(meta: Meta?): Boolean {
    if (meta == null || isServerItem) return false
    return when (meta.type) {
        ContentType.MOVIE -> true
        ContentType.SERIES, ContentType.TV -> true
        else -> meta.apiType in listOf("movie", "series", "tv", "show")
    }
}
internal fun MetaDetailsViewModel.loadMoreComments(selectNextAfterLoad: Boolean = false) {
    val state = _uiState.value
    val meta = state.meta ?: return
    if (!traktCommentsEnabled || !traktAuthenticated || !supportsComments(meta)) return
    if (state.isCommentsLoading || state.isCommentsLoadingMore || state.commentsCurrentPage == 0) return
    if (state.commentsPageCount > 0 && state.commentsCurrentPage >= state.commentsPageCount) return

    val nextPage = state.commentsCurrentPage + 1
    val currentLastCommentId = state.comments.lastOrNull()?.id
    val selectedCommentId = state.selectedComment?.id

    commentsLoadMoreJob?.cancel()
    commentsLoadMoreJob = viewModelScope.launch {
        _uiState.update { current ->
            if (current.meta?.id != meta.id) current else current.copy(isCommentsLoadingMore = true)
        }

        try {
            val page = traktCommentsService.getCommentsPage(
                meta = meta,
                fallbackItemId = itemId,
                fallbackItemType = itemType,
                targetEpisode = currentCommentsEpisodeTarget(meta),
                page = nextPage
            )

            _uiState.update { current ->
                if (current.meta?.id != meta.id) {
                    current
                } else {
                    val appended = page.items.filterNot { fetched ->
                        current.comments.any { existing -> existing.id == fetched.id }
                    }
                    val updatedComments = current.comments + appended
                    val shouldAdvanceSelection =
                        selectNextAfterLoad &&
                            current.selectedComment?.id == selectedCommentId &&
                            current.selectedComment?.id == currentLastCommentId &&
                            appended.isNotEmpty()

                    current.copy(
                        comments = updatedComments,
                        commentsCurrentPage = maxOf(current.commentsCurrentPage, page.currentPage),
                        commentsPageCount = maxOf(current.commentsPageCount, page.pageCount),
                        isCommentsLoadingMore = false,
                        commentsError = null,
                        selectedComment = if (shouldAdvanceSelection) appended.first() else current.selectedComment
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "Failed to load more Trakt comments for ${meta.id}: ${error.message}")
            _uiState.update { current ->
                if (current.meta?.id != meta.id) current else current.copy(isCommentsLoadingMore = false)
            }
        }
    }
}
internal fun MetaDetailsViewModel.openCommentOverlay(review: TraktCommentReview) {
    _uiState.update { state ->
        state.copy(selectedComment = review)
    }
}
internal fun MetaDetailsViewModel.advanceCommentOverlay(direction: Int) {
    if (direction == 0) return
    val state = _uiState.value
    val selected = state.selectedComment ?: return
    val selectedIndex = state.comments.indexOfFirst { it.id == selected.id }
    if (selectedIndex < 0) return

    val targetIndex = selectedIndex + direction
    if (targetIndex in state.comments.indices) {
        _uiState.update { current ->
            if (current.selectedComment?.id != selected.id) {
                current
            } else {
                current.copy(selectedComment = current.comments.getOrNull(targetIndex) ?: current.selectedComment)
            }
        }
        return
    }

    if (direction > 0) {
        loadMoreComments(selectNextAfterLoad = true)
    }
}
internal fun MetaDetailsViewModel.dismissCommentOverlay() {
    _uiState.update { state ->
        state.copy(selectedComment = null)
    }
}
internal fun MetaDetailsViewModel.cancelCommentsRequests() {
    commentsJob?.cancel()
    commentsLoadMoreJob?.cancel()
}
internal fun MetaDetailsViewModel.selectCommentsMode(mode: CommentsMode) {
    val meta = _uiState.value.meta ?: return
    if (_uiState.value.commentsMode == mode) return
    val nextTarget = resolveCommentsEpisodeTarget(
        meta = meta,
        preferredSeason = _uiState.value.selectedSeason,
        existingTarget = _uiState.value.commentsEpisodeTarget
    )
    _uiState.update {
        it.copy(
            commentsMode = mode,
            commentsEpisodeTarget = nextTarget,
            selectedComment = null
        )
    }
    if (traktCommentsEnabled && traktAuthenticated && supportsComments(meta)) {
        loadComments(meta, forceRefresh = true)
    }
}
internal fun MetaDetailsViewModel.selectCommentsEpisode(video: Video) {
    val meta = _uiState.value.meta ?: return
    if (_uiState.value.commentsEpisodeTarget?.id == video.id && _uiState.value.commentsMode == CommentsMode.EPISODE) {
        return
    }
    _uiState.update {
        it.copy(
            commentsMode = CommentsMode.EPISODE,
            commentsEpisodeTarget = video,
            selectedComment = null
        )
    }
    if (traktCommentsEnabled && traktAuthenticated && supportsComments(meta)) {
        loadComments(meta, forceRefresh = true)
    }
}
internal fun MetaDetailsViewModel.currentCommentsEpisodeTarget(meta: Meta): Video? {
    val state = _uiState.value
    if (state.commentsMode != CommentsMode.EPISODE) return null
    return resolveCommentsEpisodeTarget(
        meta = meta,
        preferredSeason = state.selectedSeason,
        existingTarget = state.commentsEpisodeTarget
    )
}
internal fun MetaDetailsViewModel.resolveCommentsEpisodeTarget(
    meta: Meta,
    preferredSeason: Int,
    existingTarget: Video?
): Video? {
    val allEpisodes = meta.videos.filter { it.season != null && it.episode != null }
    if (allEpisodes.isEmpty()) return null

    existingTarget
        ?.takeIf { target ->
            allEpisodes.any { episode ->
                episode.season == target.season && episode.episode == target.episode
            }
        }
        ?.let { return it }

    val nextToWatch = _uiState.value.nextToWatch
    nextToWatch?.nextVideoId
        ?.let { nextVideoId ->
            allEpisodes.firstOrNull { episode -> episode.id == nextVideoId }
        }
        ?.let { return it }

    nextToWatch
        ?.takeIf { it.nextSeason != null && it.nextEpisode != null }
        ?.let { target ->
            allEpisodes.firstOrNull { episode ->
                episode.season == target.nextSeason && episode.episode == target.nextEpisode
            }
        }
        ?.let { return it }

    return allEpisodes.firstOrNull { it.season == preferredSeason }
        ?: allEpisodes.firstOrNull { (it.season ?: 0) > 0 }
        ?: allEpisodes.first()
}
