package com.nuvio.tv.ui.navigation

import androidx.navigation.NavHostController
import com.nuvio.tv.core.party.ActiveParty
import com.nuvio.tv.core.party.PartyMedia

/** The sources for what the party watches, in place of a player that's open. */
internal fun NavHostController.openPartyMedia(media: PartyMedia) {
    if (currentDestination?.route?.startsWith("player/") == true) popBackStack()
    navigate(
        Screen.Stream.createRoute(
            videoId = media.videoId ?: media.metaId,
            contentType = media.type,
            title = media.title,
            poster = media.poster,
            backdrop = media.background,
            logo = media.logo,
            season = media.season,
            episode = media.episode,
            episodeName = media.episodeTitle,
            contentId = media.metaId,
            contentName = media.title,
            manualSelection = true
        )
    )
}

/** Watch with [party], from the gear panel: a player that already has its title stays as it is. */
internal fun NavHostController.openParty(party: ActiveParty) {
    if (!party.isWatchingHere) openPartyMedia(party.media)
}
