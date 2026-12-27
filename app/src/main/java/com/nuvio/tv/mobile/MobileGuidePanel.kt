package com.nuvio.tv.mobile

import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel

/**
 * The guide's top panel follows the remote's highlight. Touch has none, so there it tells about the channel playing in
 * the small window. Null on a TV, or while nothing plays.
 */
internal fun playingInGuide(playing: LiveChannel?, programs: Map<String, List<EpgProgram>>, now: Long): Pair<LiveChannel, EpgProgram?>? {
    if (keyHintsShown || playing == null) return null
    return playing to programs[playing.key]?.firstOrNull { now >= it.startMs && now < it.stopMs }
}
