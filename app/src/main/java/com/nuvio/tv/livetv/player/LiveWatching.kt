package com.nuvio.tv.livetv.player

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The playlist Live TV's player is streaming from right now (null when nothing is playing). A
 * recording that drops checks this: many accounts allow one connection at a time, and watching
 * another channel from the same provider is the usual reason a recording gets cut off.
 */
object LiveWatching {
    /** Also tells the app a channel is on (Nuvio's idle slideshow stays away while one is). */
    val active = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    var sourceId: String?
        get() = active.value
        set(value) { active.value = value }
}
