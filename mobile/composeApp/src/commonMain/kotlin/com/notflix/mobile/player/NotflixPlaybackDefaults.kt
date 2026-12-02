package com.notflix.mobile.player

import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository

/**
 * Player defaults of Notflix TV that differ from NuvioMobile (`PlayerSettings` of the TV). They only
 * apply with the Notflix look and only until the user picks a value; Nuvio keeps its own defaults.
 */
object NotflixPlaybackDefaults {
    /** The TV's `streamReuseLastLinkEnabled` default. */
    const val REUSE_LAST_LINK = true

    /** The TV's `streamReuseLastLinkCacheHours` default (one week). */
    const val REUSE_LAST_LINK_HOURS = 168

    private fun notflix(): Boolean = runCatching {
        NotflixAppearanceRepository.ensureLoaded()
        NotflixAppearanceRepository.appearance.value == AppAppearance.NOTFLIX
    }.getOrDefault(false)

    fun reuseLastLink(nuvioDefault: Boolean): Boolean = if (notflix()) REUSE_LAST_LINK else nuvioDefault

    fun reuseLastLinkHours(nuvioDefault: Int): Int = if (notflix()) REUSE_LAST_LINK_HOURS else nuvioDefault
}
