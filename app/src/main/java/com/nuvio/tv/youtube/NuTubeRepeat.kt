package com.nuvio.tv.youtube

import android.content.Context

/**
 * What happens when a nuTube video ends, as SmartTube's repeat button offers it. The player's repeat button steps
 * through these. Play Next and Stop After are the Autoplay setting (kept); Repeat This Video lasts for the session.
 */
enum class NuTubeRepeat {
    /** The next video plays. */
    NEXT,
    /** This video plays again. */
    ONE,
    /** Playback stops and the player closes. */
    STOP;

    /** The mode after this one on the button. */
    fun next(): NuTubeRepeat = entries[(ordinal + 1) % entries.size]

    /** How many presses of the button turn Autoplay on, or off when it is on: a phone's switch for it. */
    fun pressesToAutoplay(): Int = if (this == STOP) 1 else 2

    companion object {
        /** The mode a new video starts in: Play Next or Stop After, from the Autoplay setting. */
        fun initial(context: Context): NuTubeRepeat = if (YouTubeSettings.autoplayNext(context)) NEXT else STOP
    }
}
