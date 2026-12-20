package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.navigation.DetailEntryEpisodeFocus

import androidx.compose.ui.semantics.selected
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video

/** The episode Details opens on (Next Up from Home): matched by id, else by season and episode. */
internal fun DetailEntryEpisodeFocus.resolveEpisode(videos: List<Video>): Video? =
    videos.firstOrNull { videoId.isNotBlank() && it.id == videoId && it.season != null }
        ?: videos.firstOrNull { it.season == season && it.episode == episode }

internal data class DetailReturnEpisodeFocusRequest(
    val season: Int?,
    val episode: Int?,
    val allowSeasonAdvance: Boolean = true
)

internal fun resolveDetailReturnEpisodeFocusTarget(
    meta: Meta,
    request: DetailReturnEpisodeFocusRequest?
): Video? {
    val requestedSeason = request?.season ?: return null
    val requestedEpisode = request.episode ?: return null

    val orderedEpisodes = meta.videos
        .filter { it.season != null && it.episode != null }
        .sortedWith(compareBy({ it.season }, { it.episode }))
    if (orderedEpisodes.isEmpty()) return null

    val matchedIndex = orderedEpisodes.indexOfFirst {
        it.season == requestedSeason && it.episode == requestedEpisode
    }
    if (matchedIndex < 0) return null

    return orderedEpisodes[matchedIndex]
}

internal data class SeasonEpisodes(val season: Int, val episodes: List<Video>)

internal fun resolveVisibleEpisodeRestoreId(
    requestedId: String?,
    episodesForSeason: List<Video>,
    nextVideoId: String?
): String? {
    requestedId?.let { id ->
        if (episodesForSeason.any { it.id == id }) return id
    }
    nextVideoId?.let { id ->
        if (episodesForSeason.any { it.id == id }) return id
    }
    return episodesForSeason.firstOrNull()?.id
}

internal fun resolveReturnFocusSeason(
    playedSeason: Int?,
    selectedSeason: Int,
    nextSeason: Int?,
    availableSeasons: Collection<Int>,
    hasWaitedForSeasonAdvance: Boolean = false
): Int? {
    val next = nextSeason?.takeIf { it in availableSeasons }
    val played = playedSeason?.takeIf { it in availableSeasons }
    val selected = selectedSeason.takeIf { it in availableSeasons }
    return when {
        next != null && played != null && next > played -> next
        hasWaitedForSeasonAdvance &&
            selected != null &&
            played != null &&
            selected > played -> selected
        played != null -> played
        next != null -> next
        else -> selected
    }
}

internal fun isLastEpisodeOfSeason(
    allVideos: List<Video>,
    season: Int?,
    episode: Int?
): Boolean {
    if (season == null || episode == null) return false
    val lastEpisode = allVideos
        .filter { it.season == season }
        .mapNotNull { it.episode }
        .maxOrNull() ?: return false
    return episode >= lastEpisode
}

internal fun hasLaterAvailableSeason(
    playedSeason: Int?,
    availableSeasons: Collection<Int>
): Boolean = playedSeason != null && availableSeasons.any { it > playedSeason }

internal fun shouldWaitForReturnFocusSeasonAdvance(
    playedSeason: Int?,
    playedEpisode: Int?,
    nextSeason: Int?,
    allVideos: List<Video>,
    availableSeasons: Collection<Int>
): Boolean {
    if (!isLastEpisodeOfSeason(allVideos, playedSeason, playedEpisode)) return false
    if (!hasLaterAvailableSeason(playedSeason, availableSeasons)) return false
    return nextSeason == null || (playedSeason != null && nextSeason <= playedSeason)
}

internal sealed class ReturnFocusStep {
    data object WaitForSeasonAdvance : ReturnFocusStep()
    data class SelectSeason(val season: Int) : ReturnFocusStep()
    data class RestoreEpisode(val episodeId: String, val consumeRequest: Boolean) : ReturnFocusStep()
    data object Idle : ReturnFocusStep()
}

internal fun resolveImmediateNextEpisodeId(
    allVideos: List<Video>,
    fromEpisodeId: String?,
    nextVideoId: String?
): String? {
    if (fromEpisodeId == null || nextVideoId == null || fromEpisodeId == nextVideoId) return null
    val ordered = allVideos
        .filter { it.season != null && it.episode != null }
        .sortedWith(compareBy({ it.season }, { it.episode }))
    val index = ordered.indexOfFirst { it.id == fromEpisodeId }
    if (index < 0 || index + 1 >= ordered.size) return null
    return ordered[index + 1].id.takeIf { it == nextVideoId }
}

internal fun resolveReturnFocusStep(
    playedSeason: Int?,
    playedEpisode: Int?,
    selectedSeason: Int,
    nextSeason: Int?,
    availableSeasons: Collection<Int>,
    allVideos: List<Video>,
    requestedEpisodeId: String?,
    episodesForSeason: List<Video>,
    nextVideoId: String?,
    alreadyRestoredId: String?,
    hasWaitedForSeasonAdvance: Boolean,
    allowWaitForSeasonAdvance: Boolean = true
): ReturnFocusStep {
    val advancedNextId = resolveImmediateNextEpisodeId(
        allVideos = allVideos,
        fromEpisodeId = requestedEpisodeId,
        nextVideoId = nextVideoId
    )
    val focusEpisodeId = advancedNextId ?: requestedEpisodeId
    val focusVideo = focusEpisodeId?.let { id -> allVideos.firstOrNull { it.id == id } }
    val focusSeason = focusVideo?.season ?: playedSeason
    val focusEpisode = focusVideo?.episode ?: playedEpisode

    val waitingForAdvance = allowWaitForSeasonAdvance &&
        advancedNextId == null &&
        shouldWaitForReturnFocusSeasonAdvance(
            playedSeason = playedSeason,
            playedEpisode = playedEpisode,
            nextSeason = nextSeason,
            allVideos = allVideos,
            availableSeasons = availableSeasons
        )
    val bingeAheadOfProgress = nextSeason != null &&
        playedSeason != null &&
        nextSeason < playedSeason
    if (waitingForAdvance && !hasWaitedForSeasonAdvance && !bingeAheadOfProgress) {
        return ReturnFocusStep.WaitForSeasonAdvance
    }

    val exitIsFinale = isLastEpisodeOfSeason(allVideos, focusSeason, focusEpisode)
    val seasonToShow = when {
        advancedNextId != null ->
            focusSeason?.takeIf { it in availableSeasons }
        requestedEpisodeId != null && !exitIsFinale ->
            playedSeason?.takeIf { it in availableSeasons }
                ?: resolveReturnFocusSeason(
                    playedSeason = playedSeason,
                    selectedSeason = selectedSeason,
                    nextSeason = nextSeason,
                    availableSeasons = availableSeasons,
                    hasWaitedForSeasonAdvance = hasWaitedForSeasonAdvance
                )
        else -> resolveReturnFocusSeason(
            playedSeason = playedSeason,
            selectedSeason = selectedSeason,
            nextSeason = nextSeason,
            availableSeasons = availableSeasons,
            hasWaitedForSeasonAdvance = hasWaitedForSeasonAdvance
        )
    }
    if (seasonToShow != null && seasonToShow != selectedSeason) {
        return ReturnFocusStep.SelectSeason(seasonToShow)
    }

    val restoreEpisodeId = resolveVisibleEpisodeRestoreId(
        requestedId = focusEpisodeId,
        episodesForSeason = episodesForSeason,
        nextVideoId = nextVideoId
    ) ?: return ReturnFocusStep.Idle

    if (restoreEpisodeId == alreadyRestoredId) {
        return ReturnFocusStep.Idle
    }

    return ReturnFocusStep.RestoreEpisode(
        episodeId = restoreEpisodeId,
        consumeRequest = !waitingForAdvance || bingeAheadOfProgress
    )
}

internal const val RETURN_FOCUS_SEASON_ADVANCE_WAIT_MS = 400L
