package com.nuvio.tv.radio

import com.music.bitchord.data.model.Song

/**
 * Picks a radio stream up again when it drops: a few tries, a few seconds apart, before the player
 * shows its error. The count starts over once the station plays again.
 */
internal object RadioReconnect {
    const val DELAY_MS = 3_000L
    private const val TRIES = 5

    private var stationId: String? = null
    private var tries = 0

    /** True while [song] is a station that still has tries left; counts this one. */
    @Synchronized
    fun shouldRetry(song: Song?): Boolean {
        if (song == null || !RadioStation.isRadio(song)) return false
        if (song.videoId != stationId) {
            stationId = song.videoId
            tries = 0
        }
        return ++tries <= TRIES
    }

    /** The station plays again: a later drop gets all its tries. */
    @Synchronized
    fun playing(song: Song?) {
        if (song?.videoId == stationId) tries = 0
    }
}
