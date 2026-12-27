package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.nuvio.tv.domain.model.NextToWatch
import com.nuvio.tv.domain.model.Video

// From NuvioTV 1.2.0-beta.9's MetaDetailsScreen.kt: where Down from the season tabs lands in the
// episodes row, and the row's focus group that sends it there.

internal fun resolveSeasonEpisodeFocusId(
    episodesForSeason: List<Video>,
    lastFocusedEpisodeId: String?,
    nextToWatch: NextToWatch?,
    defaultSeriesVideoId: String?,
    isRestoringEpisode: Boolean
): String? {
    val nextEpisodeId = if (isRestoringEpisode) {
        null
    } else {
        nextToWatch?.nextVideoId
            ?: nextToWatch?.let { ntw -> episodesForSeason.firstOrNull { it.season == ntw.nextSeason && it.episode == ntw.nextEpisode }?.id }
            ?: defaultSeriesVideoId?.takeIf { defaultId -> episodesForSeason.any { it.id == defaultId } }
    }
    val preferredEpisodeId = lastFocusedEpisodeId
        ?: nextEpisodeId?.takeIf { episodesForSeason.any { ep -> ep.id == it } }
    return preferredEpisodeId?.takeIf { id -> episodesForSeason.any { it.id == id } }
        ?: episodesForSeason.firstOrNull()?.id
}

internal fun Modifier.episodeRowFocusLanding(
    landingFocusRequester: FocusRequester,
    isCurrentRow: Boolean,
    resolveTarget: () -> FocusRequester?
): Modifier = focusRequester(landingFocusRequester)
    .focusProperties {
        onEnter = {
            if (isCurrentRow) {
                resolveTarget()?.tryRequestFocus()
            }
        }
    }
    .focusGroup()
