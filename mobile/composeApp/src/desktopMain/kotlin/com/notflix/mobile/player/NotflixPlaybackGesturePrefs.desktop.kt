package com.notflix.mobile.player

internal actual object NotflixPlaybackGestureStorage {
    private var doubleTap: Boolean? = null
    private var seekBack: Int? = null
    private var seekForward: Int? = null
    private var subtitlesOnRewind: Boolean? = null

    actual fun loadDoubleTapSeekEnabled(): Boolean? = doubleTap
    actual fun saveDoubleTapSeekEnabled(enabled: Boolean) { doubleTap = enabled }
    actual fun loadSeekBackwardSeconds(): Int? = seekBack
    actual fun saveSeekBackwardSeconds(seconds: Int) { seekBack = seconds }
    actual fun loadSeekForwardSeconds(): Int? = seekForward
    actual fun saveSeekForwardSeconds(seconds: Int) { seekForward = seconds }
    actual fun loadSubtitlesOnRewind(): Boolean? = subtitlesOnRewind
    actual fun saveSubtitlesOnRewind(enabled: Boolean) { subtitlesOnRewind = enabled }
}
