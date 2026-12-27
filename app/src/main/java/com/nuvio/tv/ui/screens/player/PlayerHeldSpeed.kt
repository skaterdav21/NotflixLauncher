package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.flow.update

/** Twice the speed while a finger or OK is held on a nuTube video. The speed picked for the video stays as it is. */
internal const val HELD_SPEED = 2f

/** False when it can't be sped up right now: paused, live, or a watch party someone else leads. */
internal fun PlayerViewModel.startHeldSpeed(): Boolean {
    val state = uiState.value
    if (!state.isPlaying || playbackTimeline.value.isLive || controller.partyBlocksControl()) return false
    controller.setPlaybackSpeedInternal(HELD_SPEED)
    return true
}

internal fun PlayerViewModel.endHeldSpeed() = controller.setPlaybackSpeedInternal(uiState.value.playbackSpeed)

/** A pinch on a full-screen video: it fills the screen or fits in it, for this video only. */
internal fun PlayerViewModel.fillScreen(fill: Boolean) {
    controller._uiState.update {
        if (it.tunnelingEnabled) it else it.copy(aspectMode = if (fill) AspectMode.FULL_SCREEN else AspectMode.ORIGINAL)
    }
}
