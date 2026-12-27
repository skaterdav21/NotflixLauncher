package com.nuvio.tv.ui.screens.discover

import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.player.DiscoverMixReturn
import com.nuvio.tv.core.player.DiscoverMixSession
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** Lets the navigation graph ask whether the player is playing for a mix. */
@HiltViewModel
class DiscoverMixNavViewModel @Inject constructor(private val session: DiscoverMixSession) : ViewModel() {
    fun playbackEnded(contentId: String?): Boolean = session.returnFromPlayer(contentId, DiscoverMixReturn.ENDED)

    fun nextChosen(contentId: String?): Boolean = session.returnFromPlayer(contentId, DiscoverMixReturn.NEXT)

    fun backPressed(contentId: String?, watched: Boolean): Boolean =
        session.returnFromPlayer(contentId, if (watched) DiscoverMixReturn.WATCHED else DiscoverMixReturn.LEFT)
}
