package com.nuvio.tv.music

/**
 * Launcher: lets another screen (the Home Music pill) ask the Music page to open straight onto Now Playing.
 * The Music page reads it once when it starts. Fork file; MusicScreen makes the one call.
 */
object MusicLaunchRequest {
    @Volatile
    private var openNowPlaying = false

    fun requestNowPlaying() {
        openNowPlaying = true
    }

    /** True once if Now Playing was asked for, then it is cleared. */
    fun consumeNowPlaying(): Boolean {
        val asked = openNowPlaying
        openNowPlaying = false
        return asked
    }
}
