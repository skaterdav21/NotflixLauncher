package com.nuvio.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import com.nuvio.tv.domain.model.DiscoverFeature
import com.nuvio.tv.domain.model.discoverAskTargetOnClose
import com.nuvio.tv.ui.discover.DiscoverRatingViewModel

/** Discover's "how was it?" as the player closes, once per player: (completed, continuesToNextEpisode). */
@Composable
internal fun rememberDiscoverAskOffer(uiState: PlayerUiState, contentId: String?): (Boolean, Boolean) -> Unit {
    val ratings: DiscoverRatingViewModel? = if (DiscoverFeature.available) hiltViewModel() else null
    var offered by remember { mutableStateOf(false) }
    return { completed, continuesToNextEpisode ->
        val target = discoverAskTargetOnClose(
            alreadyOffered = offered,
            continuesToNextEpisode = continuesToNextEpisode,
            completed = completed,
            contentId = contentId,
            contentType = uiState.contentType,
            name = uiState.contentName ?: uiState.title,
            season = uiState.currentSeason,
            nextEpisodeSeason = uiState.nextEpisode?.takeIf { it.mixName == null }?.season
        )
        if (target != null) {
            offered = true
            ratings?.offerAsk(target)
        }
    }
}
