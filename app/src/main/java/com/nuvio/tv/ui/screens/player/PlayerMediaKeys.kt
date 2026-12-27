package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent

/**
 * The remote's Play/Pause, Play and Pause keys always belong to the video on screen.
 *
 * The player used to take them only when pressed with no side panel open, and never their release. Whatever it let
 * through, Android handed to a media session, often Music's (the last one that played), so the press started the
 * music instead of pausing the video. Here both the press and the release are taken in every state; a held key acts
 * once.
 *
 * Returns true when [event] was one of those keys.
 */
internal fun PlayerViewModel.handleRemoteMediaKey(event: KeyEvent, pauseOverlayShowing: Boolean): Boolean {
    val code = event.keyCode
    if (code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && code != KeyEvent.KEYCODE_MEDIA_PLAY && code != KeyEvent.KEYCODE_MEDIA_PAUSE) {
        return false
    }
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
        when (code) {
            // From the pause overlay, one press resumes.
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                onEvent(if (pauseOverlayShowing) PlayerEvent.OnSetPlaybackPaused(paused = false) else PlayerEvent.OnPlayPause)
            KeyEvent.KEYCODE_MEDIA_PLAY -> setRemotePaused(false)
            KeyEvent.KEYCODE_MEDIA_PAUSE -> setRemotePaused(true)
        }
    }
    return true
}
